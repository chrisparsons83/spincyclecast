package com.spincyclecast.hub.queue

import com.spincyclecast.hub.storage.Ride
import com.spincyclecast.hub.storage.RideDao
import com.spincyclecast.hub.youtube.YouTubeGateway
import com.spincyclecast.hub.youtube.YouTubeSignInNeeded
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Where writing a ride's Ride Queue to YouTube has got to. [dropped] lists
 * the queued videos YouTube no longer plays, which the Ride Screen tells the
 * rider about.
 */
sealed interface RidePlaylist {
    val dropped: List<QueuedVideo>

    /** No playlist: no Ride Queue was built, or none of it can still be played. */
    data class NoQueue(override val dropped: List<QueuedVideo> = emptyList()) : RidePlaylist

    /** The queue is being checked and written. */
    data class Writing(override val dropped: List<QueuedVideo> = emptyList()) : RidePlaylist

    /** The playlist [playlistId] holds the queue, ready for the TV to open. */
    data class Ready(val playlistId: String, override val dropped: List<QueuedVideo> = emptyList()) : RidePlaylist

    /** YouTube couldn't be reached or refused, so there is no playlist; the ride records anyway. */
    data class Failed(override val dropped: List<QueuedVideo> = emptyList()) : RidePlaylist
}

/**
 * Turns each ride's Ride Queue into a fresh private YouTube playlist, which
 * the TV Companion plays in YouTube's own TV app (ADR 0001). Just before
 * writing, the queue is checked against YouTube again and anything that can
 * no longer be played is dropped. Once the new playlist is written, earlier
 * rides' playlists are deleted, so the rider's account never fills with them.
 */
class RidePlaylists(
    private val gateway: YouTubeGateway,
    /** The rider's country, by ISO 3166-1 alpha-2 code, for region-blocked videos; null when unknown. */
    private val region: String?,
) {
    /**
     * Writes [queue], the Ride Queue of [ride], publishing each stage to
     * [playlist]; the playlist is titled by the ride's start in its time
     * zone. Videos dropped are dropped from the queue stored with the ride
     * too. Never throws for YouTube's failures: they end in
     * [RidePlaylist.Failed].
     */
    suspend fun write(ride: Ride, queue: List<QueuedVideo>, rides: RideDao, playlist: MutableStateFlow<RidePlaylist>) {
        val rideId = ride.id
        if (queue.isEmpty()) {
            playlist.value = RidePlaylist.NoQueue()
            return
        }
        playlist.value = RidePlaylist.Writing()
        var dropped = emptyList<QueuedVideo>()
        try {
            val playable = gateway.videoDetails(queue.map { it.videoId })
                .filter { it.playableIn(region) }
                .map { it.id }
                .toSet()
            val kept = queue.filter { it.videoId in playable }
            dropped = queue - kept.toSet()
            if (dropped.isNotEmpty()) rides.replaceQueue(rideId, kept)
            if (kept.isEmpty()) {
                playlist.value = RidePlaylist.NoQueue(dropped)
                return
            }
            playlist.value = RidePlaylist.Writing(dropped)
            val playlistId = gateway.createPrivatePlaylist(title(ride.startedAt, ZoneId.of(ride.timeZone)))
            // Kept before filling, so a playlist left half-written is still deleted after the next ride.
            rides.setPlaylistId(rideId, playlistId)
            kept.forEach { gateway.addToPlaylist(playlistId, it.videoId) }
            playlist.value = RidePlaylist.Ready(playlistId, dropped)
        } catch (_: IOException) {
            playlist.value = RidePlaylist.Failed(dropped)
            return
        } catch (_: YouTubeSignInNeeded) {
            playlist.value = RidePlaylist.Failed(dropped)
            return
        }
        deleteEarlierPlaylists(rideId, rides)
    }

    /**
     * Deletes [ride]'s playlist as the ride itself is deleted, so a discarded
     * ride leaves none behind; when YouTube can't be reached it stays in the
     * rider's account.
     */
    suspend fun deleteFor(ride: Ride) {
        val playlistId = ride.playlistId ?: return
        try {
            gateway.deletePlaylist(playlistId)
        } catch (_: IOException) {
            // Left behind; the rider can delete it in YouTube.
        } catch (_: YouTubeSignInNeeded) {
            // As above.
        }
    }

    /**
     * Deletes every playlist [rides] still holds, as the Sandbox is thrown
     * away, so its playlists don't stay in the rider's account for good; one
     * YouTube can't delete stays there.
     */
    suspend fun deleteAll(rides: RideDao) {
        for (ride in rides.ridesWithPlaylists()) deleteFor(ride)
    }

    /**
     * Deletes the playlists of rides before [rideId]; one that fails to
     * delete stays kept and is tried again after the next ride.
     */
    private suspend fun deleteEarlierPlaylists(rideId: Long, rides: RideDao) {
        for (earlier in rides.ridesWithPlaylistsBesides(rideId)) {
            val playlistId = earlier.playlistId ?: continue
            try {
                gateway.deletePlaylist(playlistId)
            } catch (_: IOException) {
                continue
            } catch (_: YouTubeSignInNeeded) {
                return
            }
            rides.setPlaylistId(earlier.id, null)
        }
    }

    private companion object {
        private val TITLE_TIME = DateTimeFormatter.ofPattern("MMM d, h:mm a", Locale.US)

        /** The playlist's title, such as "Ride · Dec 3, 6:40 pm", from the ride's start in the rider's time zone. */
        fun title(startedAt: Instant, zone: ZoneId): String {
            val time = TITLE_TIME.format(startedAt.atZone(zone))
            return "Ride · " + time.replace("AM", "am").replace("PM", "pm")
        }
    }
}
