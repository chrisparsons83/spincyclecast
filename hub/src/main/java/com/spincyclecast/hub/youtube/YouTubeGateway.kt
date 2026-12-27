package com.spincyclecast.hub.youtube

import java.io.IOException
import java.net.HttpURLConnection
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

    /** The channel [channelId], subscribed to or not; null when the API doesn't know it. */
    suspend fun channel(channelId: String): Channel?

    /**
     * One page of [playlistId]'s items, newest first for a channel's uploads
     * playlist; a playlist the API can't find, as for a channel that never
     * uploaded, reads as empty.
     */
    suspend fun playlistItems(playlistId: String, pageToken: String? = null): PlaylistPage

    /**
     * The rider's own playlists. YouTube doesn't list Watch Later here, and
     * the API can't read it.
     */
    suspend fun ownPlaylists(): List<Playlist>

    /** One page of the videos the rider has liked, latest like first. */
    suspend fun likedVideos(pageToken: String? = null): VideoPage

    /**
     * One page of the videos matching [query], only [channelId]'s when given.
     * Searches draw on their own allowance of 100 a day; past it this throws
     * [SearchLimitReached].
     */
    suspend fun search(query: String, channelId: String? = null, pageToken: String? = null): SearchPage

    /**
     * The stream [channelId] is live with right now, or null when it isn't:
     * one search call, so it draws on the day's searches and throws
     * [SearchLimitReached] past them.
     */
    suspend fun liveStream(channelId: String): VideoDetails?

    /** Details of each video in [videoIds] the API still knows; any number of ids, fetched 50 at a time. */
    suspend fun videoDetails(videoIds: List<String>): List<VideoDetails>

    /** Creates a private playlist titled [title] in the rider's account; returns its id. */
    suspend fun createPrivatePlaylist(title: String): String

    /** Adds the video [videoId] to the end of the playlist [playlistId]. */
    suspend fun addToPlaylist(playlistId: String, videoId: String)

    /**
     * The ids of every video in [playlistId], in order, whatever their state.
     * Unlike [playlistItems], a playlist the API can't find is a failure.
     */
    suspend fun playlistVideoIds(playlistId: String): List<String>

    /** Deletes the rider's playlist [playlistId]; one already gone counts as deleted. */
    suspend fun deletePlaylist(playlistId: String)
}

/** A YouTube channel and the playlist that holds its uploads. */
data class Channel(val id: String, val title: String, val uploadsPlaylistId: String)

/** One page of a playlist; [nextPageToken] is null on the last page. */
data class PlaylistPage(val items: List<PlaylistItem>, val nextPageToken: String?)

/** One of the rider's own YouTube playlists. */
data class Playlist(val id: String, val title: String, val videoCount: Int)

/** One page of videos with their details; [nextPageToken] is null on the last page. */
data class VideoPage(val videos: List<VideoDetails>, val nextPageToken: String?)

/** One page of search results, best match first; [nextPageToken] is null on the last page. */
data class SearchPage(val videoIds: List<String>, val nextPageToken: String?)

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
    val privacy: Privacy,
    /** Where the video may be played; null when it plays everywhere. */
    val regionRestriction: RegionRestriction?,
)

/** Whether a video is an ordinary upload, a stream live now, or a stream yet to start. */
enum class Broadcast { None, Live, Upcoming }

enum class Privacy { Public, Unlisted, Private }

/**
 * The countries a video is limited to, by ISO 3166-1 alpha-2 code: only
 * [allowed] ones when that is set, so none when it is empty, and never
 * [blocked] ones.
 */
data class RegionRestriction(val allowed: Set<String>? = null, val blocked: Set<String> = emptySet()) {
    /** Whether the video can't play in [region]; with the region unknown, only a video allowed nowhere is blocked. */
    fun blocks(region: String?): Boolean = when (region) {
        null -> allowed?.isEmpty() == true
        else -> region in blocked || (allowed != null && region !in allowed)
    }
}

/** The API answered a [call] with a failure: its HTTP [status], and the first [reason] it gave, such as `videoNotFound`. */
class YouTubeRefused(val call: String, val status: Int, val reason: String?) :
    IOException("YouTube $call answered $status" + reason?.let { " ($it)" }.orEmpty()) {

    /** The API doesn't know the playlist or video asked about. */
    val isNotFound: Boolean get() = status == HttpURLConnection.HTTP_NOT_FOUND

    /** The day's quota for the call is spent. */
    val isQuotaUsedUp: Boolean get() = status == HttpURLConnection.HTTP_FORBIDDEN && reason in QUOTA_REASONS

    private companion object {
        val QUOTA_REASONS = setOf("quotaExceeded", "dailyLimitExceeded")
    }
}

/** The day's 100 searches are used up; YouTube's other calls still work. */
class SearchLimitReached : IOException("YouTube's searches for today are used up")

/** The rider hasn't signed in to YouTube, or has withdrawn the app's access. */
class YouTubeSignInNeeded : Exception("Sign in to YouTube")
