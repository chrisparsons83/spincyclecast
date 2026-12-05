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

    /** False makes every call throw [YouTubeSignInNeeded]. */
    var signedIn = true

    /** True makes every call fail as if the network were down. */
    var offline = false

    /** Searches the rider has left today; past zero, search throws [SearchLimitReached]. */
    var searchesLeftToday = 100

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

    override suspend fun videoDetails(videoIds: List<String>): List<VideoDetails> {
        check()
        val byId = uploads.values.flatten().associateBy { it.id }
        return videoIds.filterNot { it in deleted }.mapNotNull { byId[it] }
    }

    private fun check() {
        if (offline) throw IOException("offline")
        if (!signedIn) throw YouTubeSignInNeeded()
    }
}
