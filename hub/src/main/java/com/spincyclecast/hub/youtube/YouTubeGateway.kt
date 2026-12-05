package com.spincyclecast.hub.youtube

import java.time.Instant

/**
 * The Ride Hub's only door to the YouTube Data API. The app talks to the real
 * API through [HttpYouTubeGateway]; CI uses a fake, so the Ride Queue builder
 * runs without OAuth or quota.
 *
 * Every call throws [YouTubeSignInNeeded] when the rider isn't signed in, and
 * an [java.io.IOException] when the API can't be reached or refuses.
 */
interface YouTubeGateway {
    /** Every channel the rider subscribes to, with its uploads playlist. */
    suspend fun subscriptions(): List<Channel>

    /**
     * One page of [playlistId]'s items, newest first for a channel's uploads
     * playlist; a playlist the API can't find, as for a channel that never
     * uploaded, reads as empty.
     */
    suspend fun playlistItems(playlistId: String, pageToken: String? = null): PlaylistPage

    /** Details of each video in [videoIds] the API still knows; any number of ids, fetched 50 at a time. */
    suspend fun videoDetails(videoIds: List<String>): List<VideoDetails>
}

/** A YouTube channel and the playlist that holds its uploads. */
data class Channel(val id: String, val title: String, val uploadsPlaylistId: String)

/** One page of a playlist; [nextPageToken] is null on the last page. */
data class PlaylistPage(val items: List<PlaylistItem>, val nextPageToken: String?)

/** A video as a playlist lists it, before its details are fetched. */
data class PlaylistItem(val videoId: String, val publishedAt: Instant)

data class VideoDetails(
    val id: String,
    val title: String,
    val channelId: String,
    val channelTitle: String,
    val publishedAt: Instant,
    /** Zero for a live stream, which has no length yet. */
    val durationSeconds: Int,
    val broadcast: Broadcast,
)

/** Whether a video is an ordinary upload, a stream live now, or a stream yet to start. */
enum class Broadcast { None, Live, Upcoming }

/** The rider hasn't signed in to YouTube, or has withdrawn the app's access. */
class YouTubeSignInNeeded : Exception("Sign in to YouTube")
