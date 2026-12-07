package com.spincyclecast.hub.youtube

import java.io.IOException
import java.time.Instant

/**
 * A YouTube account held in memory, standing in for the Data API: the rider's
 * subscriptions, each channel's uploads, the rider's playlists and likes, and
 * a search that matches titles. Pages are [pageSize] items, like
 * the API's 50-item pages.
 */
class FakeYouTubeGateway(private val pageSize: Int = 50) : YouTubeGateway {
    private val channels = mutableListOf<Channel>()
    private val subscribed = mutableListOf<Channel>()
    private val uploads = mutableMapOf<String, MutableList<VideoDetails>>()
    private val deleted = mutableSetOf<String>()
    private val playlists = mutableListOf<Playlist>()
    private val playlistVideoIds = mutableMapOf<String, List<String>>()
    private val liked = mutableListOf<VideoDetails>()
    private val written = linkedMapOf<String, WrittenPlaylist>()

    /** False makes every call throw [YouTubeSignInNeeded]. */
    var signedIn = true

    /** True makes every call fail as if the network were down. */
    var offline = false

    /** Searches the rider has left today; past zero, search throws [SearchLimitReached]. */
    var searchesLeftToday = 100

    /** True makes creating, filling and deleting playlists fail as if the API refused, while reads still work. */
    var writesFailing = false

    /** The private playlists the app has written to the rider's account and not deleted, oldest first. */
    val privatePlaylists: List<WrittenPlaylist> get() = written.values.toList()

    /** How many playlist pages have been read, to show how far a refresh looked. */
    var playlistPagesRead = 0
        private set

    /** Adds a channel, one the rider subscribes to unless [subscribed] is false. */
    fun addChannel(id: String, title: String = id, subscribed: Boolean = true): Channel =
        Channel(id, title, uploadsPlaylistId = "UU$id").also {
            channels += it
            if (subscribed) this.subscribed += it
            uploads[it.uploadsPlaylistId] = mutableListOf()
        }

    fun upload(
        channel: Channel,
        id: String,
        publishedAt: Instant,
        durationSeconds: Int = 30 * 60,
        title: String = id,
        broadcast: Broadcast = Broadcast.None,
        privacy: Privacy = Privacy.Public,
        regions: RegionRestriction? = null,
    ): VideoDetails {
        val video = VideoDetails(id, title, channel.id, channel.title, publishedAt, durationSeconds, broadcast, privacy, regions)
        val list = uploads.getValue(channel.uploadsPlaylistId)
        list += video
        list.sortByDescending { it.publishedAt }
        return video
    }

    /** Changes an uploaded video's details, as when its owner makes it private. */
    fun change(video: VideoDetails) {
        val list = uploads.values.first { list -> list.any { it.id == video.id } }
        list[list.indexOfFirst { it.id == video.id }] = video
    }

    /** Adds one of the rider's own playlists, holding [videoIds] in that order. */
    fun addPlaylist(title: String, videoIds: List<String>): Playlist =
        Playlist("PL${playlists.size + 1}", title, videoIds.size).also {
            playlists += it
            playlistVideoIds[it.id] = videoIds
        }

    /** The rider likes [video]; the latest like comes first. */
    fun like(video: VideoDetails) {
        liked.add(0, video)
    }

    /** Deletes the video [id]: playlists still list it, but its details are gone, as the API does. */
    fun delete(id: String) {
        deleted += id
    }

    override suspend fun subscriptions(): List<Channel> {
        check()
        return subscribed.toList()
    }

    override suspend fun channel(channelId: String): Channel? {
        check()
        return channels.find { it.id == channelId }
    }

    override suspend fun playlistItems(playlistId: String, pageToken: String?): PlaylistPage {
        check()
        playlistPagesRead++
        val byId = uploads.values.flatten().associateBy { it.id }
        val all = uploads[playlistId] ?: playlistVideoIds[playlistId].orEmpty().map(byId::getValue)
        val start = pageToken?.toInt() ?: 0
        val page = all.drop(start).take(pageSize)
        val next = (start + pageSize).takeIf { it < all.size }?.toString()
        return PlaylistPage(page.map { PlaylistItem(it.id, it.publishedAt) }, next)
    }

    override suspend fun ownPlaylists(): List<Playlist> {
        check()
        return playlists.toList()
    }

    override suspend fun likedVideos(pageToken: String?): VideoPage {
        check()
        val start = pageToken?.toInt() ?: 0
        val next = (start + pageSize).takeIf { it < liked.size }?.toString()
        return VideoPage(liked.drop(start).take(pageSize), next)
    }

    /** Matches titles containing [query], newest first, ignoring case. */
    override suspend fun search(query: String, channelId: String?, pageToken: String?): SearchPage {
        check()
        if (searchesLeftToday <= 0) throw SearchLimitReached()
        searchesLeftToday--
        val all = uploads.values.flatten()
            .filter { (channelId == null || it.channelId == channelId) && it.title.contains(query, ignoreCase = true) }
            .sortedByDescending { it.publishedAt }
        val start = pageToken?.toInt() ?: 0
        val next = (start + pageSize).takeIf { it < all.size }?.toString()
        return SearchPage(all.drop(start).take(pageSize).map { it.id }, next)
    }

    /** The channel's latest upload that is live; costs one search, as the real lookup does. */
    override suspend fun liveStream(channelId: String): VideoDetails? {
        check()
        if (searchesLeftToday <= 0) throw SearchLimitReached()
        searchesLeftToday--
        return uploads.values.flatten()
            .filter { it.channelId == channelId && it.broadcast == Broadcast.Live && it.id !in deleted }
            .maxByOrNull { it.publishedAt }
    }

    override suspend fun videoDetails(videoIds: List<String>): List<VideoDetails> {
        check()
        val byId = uploads.values.flatten().associateBy { it.id }
        return videoIds.filterNot { it in deleted }.mapNotNull { byId[it] }
    }

    override suspend fun createPrivatePlaylist(title: String): String {
        checkWrite()
        val id = "PLride${written.size + deletedPlaylists + 1}"
        written[id] = WrittenPlaylist(id, title, emptyList())
        return id
    }

    override suspend fun addToPlaylist(playlistId: String, videoId: String) {
        checkWrite()
        val playlist = written[playlistId] ?: throw IOException("no playlist $playlistId")
        written[playlistId] = playlist.copy(videoIds = playlist.videoIds + videoId)
    }

    override suspend fun deletePlaylist(playlistId: String) {
        checkWrite()
        if (written.remove(playlistId) != null) deletedPlaylists++
    }

    private var deletedPlaylists = 0

    private fun checkWrite() {
        check()
        if (writesFailing) throw IOException("YouTube refused the write")
    }

    private fun check() {
        if (offline) throw IOException("offline")
        if (!signedIn) throw YouTubeSignInNeeded()
    }
}

/** A private playlist the app wrote to the rider's account: its title and videos in order. */
data class WrittenPlaylist(val id: String, val title: String, val videoIds: List<String>)
