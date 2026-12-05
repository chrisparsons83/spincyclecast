package com.spincyclecast.hub.youtube

import java.io.IOException
import java.time.Instant

/**
 * A YouTube account held in memory, standing in for the Data API: the rider's
 * subscriptions and each channel's uploads. Pages are [pageSize] items, like
 * the API's 50-item pages.
 */
class FakeYouTubeGateway(private val pageSize: Int = 50) : YouTubeGateway {
    private val channels = mutableListOf<Channel>()
    private val uploads = mutableMapOf<String, MutableList<VideoDetails>>()

    /** False makes every call throw [YouTubeSignInNeeded]. */
    var signedIn = true

    /** True makes every call fail as if the network were down. */
    var offline = false

    /** How many playlist pages have been read, to show how far a refresh looked. */
    var playlistPagesRead = 0
        private set

    fun channel(id: String, title: String = id): Channel =
        Channel(id, title, uploadsPlaylistId = "UU$id").also {
            channels += it
            uploads[it.uploadsPlaylistId] = mutableListOf()
        }

    fun upload(
        channel: Channel,
        id: String,
        publishedAt: Instant,
        durationSeconds: Int = 30 * 60,
        title: String = id,
        broadcast: Broadcast = Broadcast.None,
    ): VideoDetails {
        val video = VideoDetails(id, title, channel.id, channel.title, publishedAt, durationSeconds, broadcast)
        val list = uploads.getValue(channel.uploadsPlaylistId)
        list += video
        list.sortByDescending { it.publishedAt }
        return video
    }

    override suspend fun subscriptions(): List<Channel> {
        check()
        return channels.toList()
    }

    override suspend fun playlistItems(playlistId: String, pageToken: String?): PlaylistPage {
        check()
        playlistPagesRead++
        val all = uploads[playlistId].orEmpty()
        val start = pageToken?.toInt() ?: 0
        val page = all.drop(start).take(pageSize)
        val next = (start + pageSize).takeIf { it < all.size }?.toString()
        return PlaylistPage(page.map { PlaylistItem(it.id, it.publishedAt) }, next)
    }

    override suspend fun videoDetails(videoIds: List<String>): List<VideoDetails> {
        check()
        val byId = uploads.values.flatten().associateBy { it.id }
        return videoIds.mapNotNull { byId[it] }
    }

    private fun check() {
        if (offline) throw IOException("offline")
        if (!signedIn) throw YouTubeSignInNeeded()
    }
}
