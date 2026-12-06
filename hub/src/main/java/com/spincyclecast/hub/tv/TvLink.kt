package com.spincyclecast.hub.tv

import com.spincyclecast.hub.RideHubState
import com.spincyclecast.hub.queue.RidePlaylist
import com.spincyclecast.shared.HubMessage
import com.spincyclecast.shared.PlaylistStatus
import com.spincyclecast.shared.link.Handshake
import com.spincyclecast.shared.link.LinkClient
import com.spincyclecast.shared.link.LinkSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.seconds

/** What the Ride Screen's TV chip says about the TV Companion. */
enum class TvStatus {
    /** No TV Companion found, or none answering; the ride carries on without it. */
    NotFound,

    /** The ride is reaching the TV Companion. */
    Connected,

    /** The TV Companion speaks another protocol version; the ride runs on the Ride Screen only. */
    UpdateNeeded,
}

/** Where a TV Companion's link listens. */
data class TvAddress(val host: String, val port: Int)

/** Finds the TV Companion on the network. */
fun interface TvFinder {
    /** The TV Companion's address while one is found, null while none is, for as long as it is collected. */
    fun find(): Flow<TvAddress?>
}

/**
 * The Ride Hub's side of the link to the TV Companion. During each ride it
 * looks for the TV Companion and, once both have said hello on the same
 * protocol version, sends the ride start with the ride's playlist, the
 * playlist again if it is written later, an Overlay Frame every second and
 * the ride end. The ride never waits for it: with no TV Companion found the
 * ride runs on the Ride Screen alone.
 */
class TvLink(
    private val finder: TvFinder,
    private val client: LinkClient = LinkClient(),
) {
    private val _status = MutableStateFlow(TvStatus.NotFound)
    val status: StateFlow<TvStatus> = _status.asStateFlow()

    private val _playlistStatus = MutableStateFlow<PlaylistStatus?>(null)

    /** Whether the TV Companion has the ride's playlist playing, as it last said; null when it hasn't said. */
    val playlistStatus: StateFlow<PlaylistStatus?> = _playlistStatus.asStateFlow()

    /** Sends each ride in [states] to the TV Companion, until cancelled. */
    suspend fun follow(states: Flow<RideHubState?>) {
        states
            .map { it as? RideHubState.Riding }
            .distinctUntilChanged()
            .collectLatest { ride ->
                _status.value = TvStatus.NotFound
                if (ride != null) sendToWhicheverTvIsFound(ride)
            }
    }

    /** Sends [ride] to whichever TV Companion is found, until the ride ends. */
    private suspend fun sendToWhicheverTvIsFound(ride: RideHubState.Riding) {
        finder.find().collectLatest { address ->
            _status.value = TvStatus.NotFound
            if (address != null) sendRide(ride, address)
        }
    }

    /** Sends [ride] to the TV Companion at [address] until the ride ends or the link closes. */
    private suspend fun sendRide(ride: RideHubState.Riding, address: TvAddress) {
        val handshake = ignoringLinkFailures { client.connect(address.host, address.port) } ?: return
        when (handshake) {
            is Handshake.Mismatch -> _status.value = TvStatus.UpdateNeeded
            is Handshake.Connected -> {
                _status.value = TvStatus.Connected
                try {
                    // When the link drops, the ride carries on without the TV.
                    ignoringLinkFailures { sendFrames(ride, handshake.session) }
                } finally {
                    _status.value = TvStatus.NotFound
                    _playlistStatus.value = null
                    endRide(handshake.session)
                }
            }
        }
    }

    /** Runs [block], giving null when the link fails; cancellation still goes through. */
    private inline fun <T> ignoringLinkFailures(block: () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private suspend fun sendFrames(riding: RideHubState.Riding, session: LinkSession) = coroutineScope {
        val sending = launch {
            var sentPlaylist = riding.playlist.value.readyId()
            session.send(HubMessage.RideStarted(sentPlaylist))
            launch {
                riding.playlist.collect { playlist ->
                    val id = playlist.readyId()
                    if (id != null && id != sentPlaylist) {
                        sentPlaylist = id
                        session.send(HubMessage.OpenPlaylist(id))
                    }
                }
            }
            launch { session.status.collect { _playlistStatus.value = it?.playlist } }
            while (true) {
                session.send(overlayFrame(riding.ride))
                delay(FRAME_INTERVAL)
            }
        }
        session.awaitClosed()
        sending.cancel()
    }

    private fun RidePlaylist.readyId(): String? = (this as? RidePlaylist.Ready)?.playlistId

    /** Tells the TV Companion the ride is over, so it hides the overlay, and closes the link. */
    private suspend fun endRide(session: LinkSession) = withContext(NonCancellable) {
        withTimeoutOrNull(END_TIMEOUT) {
            runCatching {
                session.send(HubMessage.RideEnded)
                session.close()
            }
        }
    }

    private companion object {
        val FRAME_INTERVAL = 1.seconds
        val END_TIMEOUT = 2.seconds
    }
}
