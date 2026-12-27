package com.spincyclecast.hub.queue

import com.spincyclecast.hub.storage.Ride
import com.spincyclecast.hub.storage.RideDao
import com.spincyclecast.hub.youtube.YouTubeGateway
import com.spincyclecast.hub.youtube.YouTubeRefused
import com.spincyclecast.hub.youtube.YouTubeSignInNeeded
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.IOException
import java.net.HttpURLConnection
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * Where writing a ride's Ride Queue to YouTube has got to. [dropped] lists
 * the queued videos YouTube no longer plays, and [notAdded] those it wouldn't
 * take into the playlist; the Ride Screen tells the rider about both.
 */
sealed interface RidePlaylist {
    val dropped: List<QueuedVideo>
    val notAdded: List<QueuedVideo> get() = emptyList()

    /** No playlist: no Ride Queue was built, or none of it can still be played. */
    data class NoQueue(override val dropped: List<QueuedVideo> = emptyList()) : RidePlaylist

    /** The queue is being checked and written. */
    data class Writing(override val dropped: List<QueuedVideo> = emptyList()) : RidePlaylist

    /** The playlist [playlistId] holds the queue, less [notAdded], ready for the TV to open. */
    data class Ready(
        val playlistId: String,
        override val dropped: List<QueuedVideo> = emptyList(),
        override val notAdded: List<QueuedVideo> = emptyList(),
    ) : RidePlaylist

    /**
     * No video could be written, for [reason], so there is nothing for the TV
     * to open; the ride records anyway.
     */
    data class Failed(val reason: PlaylistFailure, override val dropped: List<QueuedVideo> = emptyList()) : RidePlaylist
}

/** Why a Ride Queue couldn't be written to YouTube. */
sealed interface PlaylistFailure {
    data object SignInNeeded : PlaylistFailure

    /** The day's YouTube quota is used up. */
    data object QuotaUsedUp : PlaylistFailure

    /** YouTube didn't answer, or not with anything readable. */
    data object Unreachable : PlaylistFailure

    /** YouTube answered with the HTTP [status] and would not do it. */
    data class Refused(val status: Int) : PlaylistFailure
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
    /** Times the retries of a write; a test's scheduler makes it virtual. */
    private val timeSource: TimeSource = TimeSource.Monotonic,
) {
    /**
     * Writes [queue], the Ride Queue of [ride], publishing each stage to
     * [playlist]; the playlist is titled by the ride's start in its time
     * zone. Videos dropped are dropped from the queue stored with the ride
     * too, and so are any left out of a playlist that took others. Never
     * throws for YouTube's failures: with no video written they end in
     * [RidePlaylist.Failed].
     *
     * Writing [again] after that picks up the playlist [ride] already has, or
     * one an earlier try left without its id, and keeps what [playlist] said
     * was dropped.
     */
    suspend fun write(
        ride: Ride,
        queue: List<QueuedVideo>,
        rides: RideDao,
        playlist: MutableStateFlow<RidePlaylist>,
        again: Boolean = false,
    ) {
        val rideId = ride.id
        if (queue.isEmpty()) {
            playlist.value = RidePlaylist.NoQueue()
            return
        }
        var dropped = if (again) playlist.value.dropped else emptyList()
        playlist.value = RidePlaylist.Writing(dropped)
        val retries = Retries(timeSource)
        var kept = queue
        var playlistId = ride.playlistId
        val added = mutableListOf<QueuedVideo>()
        var failure: PlaylistFailure? = null
        try {
            val playable = retries.retrying { gateway.videoDetails(queue.map { it.videoId }) }
                .filter { it.playableIn(region) }
                .map { it.id }
                .toSet()
            kept = queue.filter { it.videoId in playable }
            if (kept.size < queue.size) {
                dropped = dropped + (queue - kept.toSet())
                rides.replaceQueue(rideId, kept)
            }
            if (kept.isEmpty()) {
                playlist.value = RidePlaylist.NoQueue(dropped)
                return
            }
            playlist.value = RidePlaylist.Writing(dropped)
            val id = playlistId ?: create(ride, mayExist = again, rides, retries)
            playlistId = id
            // Kept before filling, so a playlist left half-written is still deleted after the next ride.
            rides.setPlaylistId(rideId, id)
            if (rides.ride(rideId) == null) {
                // The ride was discarded while this was being written.
                gateway.deletePlaylist(id)
                return
            }
            failure = fill(id, kept, added, mayHoldSome = ride.playlistId != null, retries)
        } catch (error: IOException) {
            failure = failureOf(error)
        } catch (_: YouTubeSignInNeeded) {
            failure = PlaylistFailure.SignInNeeded
        }
        val id = playlistId
        if (id == null || added.isEmpty()) {
            playlist.value = RidePlaylist.Failed(checkNotNull(failure), dropped)
            return
        }
        val notAdded = kept - added.toSet()
        if (notAdded.isNotEmpty()) rides.replaceQueue(rideId, added)
        playlist.value = RidePlaylist.Ready(id, dropped, notAdded)
        deleteEarlierPlaylists(rideId, rides)
    }

    /**
     * Creates [ride]'s private playlist. A create that failed may still have
     * gone through, so after one (as when it [mayExist] from an earlier
     * write) an empty playlist of its title is taken up in place of making
     * another, which would sit in the rider's account for good. One that
     * another of the [rides] holds, started in the same minute, is left alone:
     * it is deleted once this ride's is written.
     */
    private suspend fun create(ride: Ride, mayExist: Boolean, rides: RideDao, retries: Retries): String {
        val title = title(ride.startedAt, ZoneId.of(ride.timeZone))
        val others = rides.ridesWithPlaylistsBesides(ride.id).map { it.playlistId }
        var mayHaveMade = mayExist
        return retries.retrying {
            val made = if (mayHaveMade) {
                gateway.ownPlaylists().find { it.title == title && it.videoCount == 0 && it.id !in others }
            } else {
                null
            }
            made?.id ?: try {
                gateway.createPrivatePlaylist(title)
            } catch (error: IOException) {
                mayHaveMade = mayHaveMade || error.mayHaveGoneThrough()
                throw error
            }
        }
    }

    /**
     * Adds [videos] to [playlistId] in order, listing each in [added] as it
     * goes in, so what went in is known even when this throws. A video
     * YouTube refuses for good is skipped; returns why the last of those was,
     * or null when every video went in.
     */
    private suspend fun fill(
        playlistId: String,
        videos: List<QueuedVideo>,
        added: MutableList<QueuedVideo>,
        mayHoldSome: Boolean,
        retries: Retries,
    ): PlaylistFailure? {
        var refusal: PlaylistFailure? = null
        for (video in videos) {
            try {
                add(playlistId, video.videoId, mayBeIn = mayHoldSome, retries)
                added += video
            } catch (error: YouTubeRefused) {
                // Out of time, or out of quota: no other video would go in either.
                if (error.isTemporaryForPlaylist() || error.isQuotaUsedUp) throw error
                refusal = failureOf(error)
            }
        }
        return refusal
    }

    /**
     * Adds [videoId] to [playlistId]. An add that failed may still have gone
     * in, so after one (as when it [mayBeIn] from an earlier write) the video
     * is looked for before it is sent again, and never goes in twice.
     */
    private suspend fun add(playlistId: String, videoId: String, mayBeIn: Boolean, retries: Retries) {
        var mayHaveGoneIn = mayBeIn
        retries.retrying(temporary = { it.isTemporaryForPlaylist() }) {
            if (mayHaveGoneIn && videoId in gateway.playlistVideoIds(playlistId)) return@retrying
            try {
                gateway.addToPlaylist(playlistId, videoId)
            } catch (error: IOException) {
                mayHaveGoneIn = mayHaveGoneIn || error.mayHaveGoneThrough()
                throw error
            }
        }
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

    /**
     * One write's allowance of [RETRY_ALLOWANCE] for calls that fail for now:
     * the time they take to fail and the pauses before trying them again.
     */
    private class Retries(private val timeSource: TimeSource) {
        private var spent = Duration.ZERO

        /**
         * Makes [call] until it succeeds, pausing for longer after each
         * failure; gives up on a failure that isn't [temporary] or once the
         * allowance is used up.
         */
        suspend fun <T> retrying(temporary: (IOException) -> Boolean = { it.isTemporary() }, call: suspend () -> T): T {
            var pause = FIRST_PAUSE
            while (true) {
                val attempt = timeSource.markNow()
                try {
                    return call()
                } catch (error: IOException) {
                    spent += attempt.elapsedNow()
                    if (!temporary(error) || spent >= RETRY_ALLOWANCE) throw error
                    val wait = minOf(pause, RETRY_ALLOWANCE - spent)
                    delay(wait)
                    spent += wait
                    pause = minOf(pause * 2, LONGEST_PAUSE)
                }
            }
        }
    }

    private companion object {
        val RETRY_ALLOWANCE = 30.seconds
        val FIRST_PAUSE = 1.seconds
        val LONGEST_PAUSE = 8.seconds

        /** Whether the same call may well work in a moment: a lost connection or the API's own error. */
        fun IOException.isTemporary(): Boolean = this !is YouTubeRefused || status >= HttpURLConnection.HTTP_INTERNAL_ERROR

        /**
         * As [isTemporary], for a call on a playlist just created: for a few
         * seconds the API may not find it, or refuse to add to it with a 409.
         * A 404 for the video itself is for good.
         */
        fun IOException.isTemporaryForPlaylist(): Boolean = when {
            isTemporary() -> true
            this !is YouTubeRefused -> false
            status == HttpURLConnection.HTTP_CONFLICT -> true
            else -> isNotFound && reason != "videoNotFound"
        }

        /** Whether the call may have done its work though it failed. */
        fun IOException.mayHaveGoneThrough(): Boolean =
            isTemporary() || (this is YouTubeRefused && status == HttpURLConnection.HTTP_CONFLICT)

        fun failureOf(error: IOException): PlaylistFailure = when {
            error !is YouTubeRefused -> PlaylistFailure.Unreachable
            error.isQuotaUsedUp -> PlaylistFailure.QuotaUsedUp
            else -> PlaylistFailure.Refused(error.status)
        }

        private val TITLE_TIME = DateTimeFormatter.ofPattern("MMM d, h:mm a", Locale.US)

        /** The playlist's title, such as "Ride · Dec 3, 6:40 pm", from the ride's start in the rider's time zone. */
        fun title(startedAt: Instant, zone: ZoneId): String {
            val time = TITLE_TIME.format(startedAt.atZone(zone))
            return "Ride · " + time.replace("AM", "am").replace("PM", "pm")
        }
    }
}
