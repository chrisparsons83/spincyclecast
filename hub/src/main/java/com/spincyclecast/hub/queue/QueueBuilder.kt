package com.spincyclecast.hub.queue

import com.spincyclecast.hub.youtube.Broadcast
import com.spincyclecast.hub.youtube.Channel
import com.spincyclecast.hub.youtube.Playlist
import com.spincyclecast.hub.youtube.Privacy
import com.spincyclecast.hub.youtube.SearchLimitReached
import com.spincyclecast.hub.youtube.VideoDetails
import com.spincyclecast.hub.youtube.YouTubeGateway
import com.spincyclecast.hub.youtube.YouTubeSignInNeeded
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException
import java.time.Clock
import java.time.Duration

/**
 * The Ride Queue builder: the sources the rider picks videos from and the
 * queue being built for the next ride. Every source hides what can't be
 * played: see [playableIn].
 */
class QueueBuilder(
    private val gateway: YouTubeGateway,
    private val wallClock: Clock,
    /** The rider's country, by ISO 3166-1 alpha-2 code, for region-blocked videos; null when unknown. */
    private val region: String?,
    private val scope: CoroutineScope,
) {
    private val _feed = MutableStateFlow(Feed())
    val feed: StateFlow<Feed> = _feed.asStateFlow()

    private val _ownPlaylists = MutableStateFlow(OwnPlaylists())

    /** The rider's own YouTube playlists, by title. */
    val ownPlaylists: StateFlow<OwnPlaylists> = _ownPlaylists.asStateFlow()

    private val _queue = MutableStateFlow<List<QueuedVideo>>(emptyList())

    /** The Ride Queue for the next ride, in play order; every ride starts with it empty. */
    val queue: StateFlow<List<QueuedVideo>> = _queue.asStateFlow()

    /** Queues [video] at the end; a video already queued stays where it is. */
    fun add(video: Video) = _queue.update { queue ->
        if (queue.any { it.videoId == video.videoId }) queue else queue + video.toQueuedVideo()
    }

    /** Takes the video [videoId] out of the queue. */
    fun remove(videoId: String) = _queue.update { queue -> queue.filterNot { it.videoId == videoId } }

    /** Moves the queued video at [from] to [to], as dragging it does. */
    fun move(from: Int, to: Int) = _queue.update { queue ->
        if (from !in queue.indices || to !in queue.indices) return@update queue
        queue.toMutableList().apply { add(to, removeAt(from)) }
    }

    /** Empties the queue once a ride has started with it, so the next ride starts with an empty one. */
    fun clear() {
        _queue.value = emptyList()
    }

    /**
     * Fetches the feed again in the background, keeping the last one showing
     * meanwhile; a no-op while a refresh is already running.
     */
    fun refreshFeed() {
        if (_feed.value.status == LoadStatus.Loading) return
        _feed.value = _feed.value.copy(status = LoadStatus.Loading)
        scope.launch {
            _feed.value = fetchOr(
                fetch = {
                    val subscriptions = gateway.subscriptions()
                    Feed(fetchFeed(subscriptions), LoadStatus.Loaded, subscriptions.sortedBy { it.title.lowercase() })
                },
                failed = { status -> _feed.value.copy(status = status) },
            )
        }
    }

    /**
     * Once the rider has signed in: the feed again, and their playlists if
     * signing in was what stopped them loading.
     */
    fun onSignedIn() {
        refreshFeed()
        if (_ownPlaylists.value.status == LoadStatus.NeedsSignIn) refreshOwnPlaylists()
    }

    /**
     * A channel's page: its whole upload history, newest first. Opens from the
     * feed, the channel list or any video, so the channel needn't be a
     * subscription.
     */
    fun channelUploads(channelId: String): VideoListing {
        var uploadsPlaylistId: String? = null
        return listing { pageToken ->
            val playlistId = uploadsPlaylistId
                ?: gateway.channel(channelId)?.uploadsPlaylistId?.also { uploadsPlaylistId = it }
                ?: return@listing VideoListing.Page(emptyList(), nextPageToken = null)
            playlistPage(playlistId, pageToken)
        }
    }

    /** Fetches the rider's own playlists unless they are already in. */
    fun loadOwnPlaylists() {
        if (_ownPlaylists.value.status != LoadStatus.Loaded) refreshOwnPlaylists()
    }

    /** Fetches the rider's own playlists again; a no-op while already fetching. */
    fun refreshOwnPlaylists() {
        if (_ownPlaylists.value.status == LoadStatus.Loading) return
        _ownPlaylists.value = _ownPlaylists.value.copy(status = LoadStatus.Loading)
        scope.launch {
            _ownPlaylists.value = fetchOr(
                fetch = { OwnPlaylists(gateway.ownPlaylists().sortedBy { it.title.lowercase() }, LoadStatus.Loaded) },
                failed = { status -> _ownPlaylists.value.copy(status = status) },
            )
        }
    }

    /** One of the rider's playlists, in the playlist's own order. */
    fun playlist(playlistId: String): VideoListing = listing { pageToken -> playlistPage(playlistId, pageToken) }

    /** The videos the rider has liked, latest like first. */
    fun liked(): VideoListing = listing { pageToken ->
        val page = gateway.likedVideos(pageToken)
        VideoListing.Page(page.videos, page.nextPageToken)
    }

    /** The channel [channelId]'s videos matching [query], from its whole history. */
    fun channelSearch(channelId: String, query: String): VideoListing = searchListing(query, channelId)

    /** Videos from any channel matching [query]. */
    fun search(query: String): VideoListing = searchListing(query, channelId = null)

    private fun searchListing(query: String, channelId: String?) = listing { pageToken ->
        val page = gateway.search(query, channelId, pageToken)
        VideoListing.Page(detailsInOrder(page.videoIds), page.nextPageToken)
    }

    private suspend fun playlistPage(playlistId: String, pageToken: String?): VideoListing.Page {
        val page = gateway.playlistItems(playlistId, pageToken)
        return VideoListing.Page(detailsInOrder(page.items.map { it.videoId }), page.nextPageToken)
    }

    /** Details of the videos [ids] in the order given; deleted ones are missing. */
    private suspend fun detailsInOrder(ids: List<String>): List<VideoDetails> {
        val byId = gateway.videoDetails(ids).associateBy { it.id }
        return ids.mapNotNull { byId[it] }
    }

    private fun listing(fetchPage: suspend (pageToken: String?) -> VideoListing.Page) = VideoListing(scope) { pageToken ->
        val page = fetchPage(pageToken)
        page.copy(videos = page.videos.filter { it.playableIn(region) })
    }

    /**
     * Every subscription's uploads from the last [FEED_DAYS] days, newest
     * first. An uploads playlist lists newest first, so each channel is read
     * only until it reaches an older upload.
     */
    private suspend fun fetchFeed(subscriptions: List<Channel>): List<Video> {
        val since = wallClock.instant() - Duration.ofDays(FEED_DAYS)
        val ids = mutableListOf<String>()
        for (channel in subscriptions) {
            var pageToken: String? = null
            do {
                val page = gateway.playlistItems(channel.uploadsPlaylistId, pageToken)
                val recent = page.items.filter { it.publishedAt >= since }
                ids += recent.map { it.videoId }
                pageToken = page.nextPageToken.takeIf { recent.size == page.items.size }
            } while (pageToken != null)
        }
        return gateway.videoDetails(ids)
            .filter { it.playableIn(region) }
            .sortedByDescending { it.publishedAt }
            .map { it.toVideo() }
    }
}

/**
 * False for what the TV couldn't play or the rider wouldn't want queued:
 * upcoming streams, Shorts, private videos and videos blocked in [region],
 * or blocked everywhere when the region is unknown. Deleted videos have no
 * details, so never get this far. YouTube's
 * `embeddable` flag is ignored: the TV plays in YouTube's own app.
 */
internal fun VideoDetails.playableIn(region: String?): Boolean =
    broadcast != Broadcast.Upcoming &&
        !(broadcast == Broadcast.None && durationSeconds <= SHORT_MAX_SECONDS) &&
        privacy != Privacy.Private &&
        regionRestriction?.blocks(region) != true

/** The longest a Short can be. */
private const val SHORT_MAX_SECONDS = 60

/** How far back the subscriptions feed reaches. */
private const val FEED_DAYS = 14L

internal fun VideoDetails.toVideo() = Video(
    videoId = id,
    title = title,
    channelId = channelId,
    channelTitle = channelTitle,
    durationSeconds = durationSeconds,
    live = broadcast == Broadcast.Live,
)

/**
 * The subscriptions feed as last fetched, and where its refresh stands, with
 * every channel the rider subscribes to, by title, for the channel list.
 */
data class Feed(
    val videos: List<Video> = emptyList(),
    val status: LoadStatus = LoadStatus.NotLoaded,
    val subscriptions: List<Channel> = emptyList(),
) {
    /** The channels with videos in the feed, by title, for the channel filter. */
    val channels: List<FeedChannel>
        get() = videos.map { FeedChannel(it.channelId, it.channelTitle) }.distinct().sortedBy { it.title.lowercase() }
}

/** The rider's own playlists as last fetched, and where their fetch stands. */
data class OwnPlaylists(val playlists: List<Playlist> = emptyList(), val status: LoadStatus = LoadStatus.NotLoaded)

data class FeedChannel(val id: String, val title: String)

/** Which feed videos to show: one channel's or all, of one length or any. */
data class FeedFilter(val channelId: String? = null, val length: LengthFilter? = null) {
    fun matches(video: Video): Boolean =
        (channelId == null || video.channelId == channelId) && (length == null || length.matches(video.durationSeconds))
}

/** The feed's length filter: under 20 minutes, 20–60 minutes, or over 60 minutes. */
enum class LengthFilter {
    Under20,
    From20To60,
    Over60,
    ;

    fun matches(durationSeconds: Int): Boolean = when (this) {
        Under20 -> durationSeconds < 20 * 60
        From20To60 -> durationSeconds in 20 * 60..60 * 60
        Over60 -> durationSeconds > 60 * 60
    }
}

/** Where fetching a source stands. */
enum class LoadStatus {
    NotLoaded,
    Loading,
    Loaded,
    NeedsSignIn,
    Failed,

    /** The day's searches are used up; only a search can end up here. */
    SearchLimitReached,
}

/**
 * The result of [fetch], or what [failed] makes of the status a failure
 * leaves a source at: sign in needed, the day's searches used up, or failed.
 */
internal inline fun <T> fetchOr(fetch: () -> T, failed: (LoadStatus) -> T): T = try {
    fetch()
} catch (_: YouTubeSignInNeeded) {
    failed(LoadStatus.NeedsSignIn)
} catch (_: SearchLimitReached) {
    failed(LoadStatus.SearchLimitReached)
} catch (_: IOException) {
    failed(LoadStatus.Failed)
}

/** A video the builder offers, from the feed or any other source. */
data class Video(
    val videoId: String,
    val title: String,
    val channelId: String,
    val channelTitle: String,
    val durationSeconds: Int,
    val live: Boolean,
)
