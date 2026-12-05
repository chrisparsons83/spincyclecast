package com.spincyclecast.hub.queue

import com.spincyclecast.hub.youtube.Broadcast
import com.spincyclecast.hub.youtube.VideoDetails
import com.spincyclecast.hub.youtube.YouTubeGateway
import com.spincyclecast.hub.youtube.YouTubeSignInNeeded
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException
import java.time.Clock
import java.time.Duration

/** The Ride Queue builder: the subscriptions feed and the queue being built for the next ride. */
class QueueBuilder(
    private val gateway: YouTubeGateway,
    private val wallClock: Clock,
    private val scope: CoroutineScope,
) {
    private val _feed = MutableStateFlow(Feed())
    val feed: StateFlow<Feed> = _feed.asStateFlow()

    private val _queue = MutableStateFlow<List<QueuedVideo>>(emptyList())

    /** The Ride Queue for the next ride, in play order; every ride starts with it empty. */
    val queue: StateFlow<List<QueuedVideo>> = _queue.asStateFlow()

    /** Queues [video] at the end; a video already queued stays where it is. */
    fun add(video: FeedVideo) = _queue.update { queue ->
        if (queue.any { it.videoId == video.videoId }) queue else queue + video.toQueuedVideo()
    }

    /** Takes the video [videoId] out of the queue. */
    fun remove(videoId: String) = _queue.update { queue -> queue.filterNot { it.videoId == videoId } }

    /** Moves the queued video at [from] to [to], as dragging it does. */
    fun move(from: Int, to: Int) = _queue.update { queue ->
        if (from !in queue.indices || to !in queue.indices) return@update queue
        queue.toMutableList().apply { add(to, removeAt(from)) }
    }

    /** Hands the queue to the ride starting now, leaving an empty one for the next ride. */
    fun takeQueue(): List<QueuedVideo> = _queue.getAndUpdate { emptyList() }

    /**
     * Fetches the feed again in the background, keeping the last one showing
     * meanwhile; a no-op while a refresh is already running.
     */
    fun refreshFeed() {
        if (_feed.value.status == FeedStatus.Refreshing) return
        _feed.value = _feed.value.copy(status = FeedStatus.Refreshing)
        scope.launch {
            _feed.value = try {
                Feed(fetchFeed(), FeedStatus.Fresh)
            } catch (_: YouTubeSignInNeeded) {
                _feed.value.copy(status = FeedStatus.NeedsSignIn)
            } catch (_: IOException) {
                _feed.value.copy(status = FeedStatus.Failed)
            }
        }
    }

    /**
     * Every subscription's uploads from the last [FEED_DAYS] days, newest
     * first. An uploads playlist lists newest first, so each channel is read
     * only until it reaches an older upload.
     */
    private suspend fun fetchFeed(): List<FeedVideo> {
        val since = wallClock.instant() - Duration.ofDays(FEED_DAYS)
        val ids = mutableListOf<String>()
        for (channel in gateway.subscriptions()) {
            var pageToken: String? = null
            do {
                val page = gateway.playlistItems(channel.uploadsPlaylistId, pageToken)
                val recent = page.items.filter { it.publishedAt >= since }
                ids += recent.map { it.videoId }
                pageToken = page.nextPageToken.takeIf { recent.size == page.items.size }
            } while (pageToken != null)
        }
        return gateway.videoDetails(ids)
            .sortedByDescending { it.publishedAt }
            .map { it.toFeedVideo() }
    }
}

/** How far back the subscriptions feed reaches. */
private const val FEED_DAYS = 14L

private fun VideoDetails.toFeedVideo() = FeedVideo(
    videoId = id,
    title = title,
    channelId = channelId,
    channelTitle = channelTitle,
    durationSeconds = durationSeconds,
    live = broadcast == Broadcast.Live,
)

/** The subscriptions feed as last fetched, and where its refresh stands. */
data class Feed(val videos: List<FeedVideo> = emptyList(), val status: FeedStatus = FeedStatus.NotLoaded) {
    /** The channels with videos in the feed, by title, for the channel filter. */
    val channels: List<FeedChannel>
        get() = videos.map { FeedChannel(it.channelId, it.channelTitle) }.distinct().sortedBy { it.title.lowercase() }
}

data class FeedChannel(val id: String, val title: String)

/** Which feed videos to show: one channel's or all, of one length or any. */
data class FeedFilter(val channelId: String? = null, val length: LengthFilter? = null) {
    fun matches(video: FeedVideo): Boolean =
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

enum class FeedStatus { NotLoaded, Refreshing, Fresh, NeedsSignIn, Failed }

/** A video in the subscriptions feed. */
data class FeedVideo(
    val videoId: String,
    val title: String,
    val channelId: String,
    val channelTitle: String,
    val durationSeconds: Int,
    val live: Boolean,
)
