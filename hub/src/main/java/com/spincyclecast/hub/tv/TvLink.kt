package com.spincyclecast.hub.tv

import com.spincyclecast.hub.RideHubState
import com.spincyclecast.hub.queue.RidePlaylist
import com.spincyclecast.hub.ride.RideInProgress
import com.spincyclecast.hub.ride.SignalState
import com.spincyclecast.hub.settings.RiderSettings
import com.spincyclecast.hub.workout.StepKind
import com.spincyclecast.shared.HubMessage
import com.spincyclecast.shared.OverlayPlacement
import com.spincyclecast.shared.OverlaySide
import com.spincyclecast.shared.OverlayStatus
import com.spincyclecast.shared.PlaylistStatus
import com.spincyclecast.shared.TvMessage
import com.spincyclecast.shared.link.Handshake
import com.spincyclecast.shared.link.LinkClient
import com.spincyclecast.shared.link.LinkSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield
import kotlin.math.pow
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime

/** What the TV chip, on wizard step 4 and the Ride Screen, says about the TV Companion. */
enum class TvStatus {
    /** No TV Companion found, or none answering; the ride carries on without it. */
    NotFound,

    /** The ride, or wizard step 4's pre-ride check, is reaching the TV Companion. */
    Connected,

    /** The TV Companion speaks another protocol version; the ride runs on the Ride Screen only. */
    UpdateNeeded,
}

/**
 * What the Ride Screen's overlay pad shows: where the TV says the Telemetry
 * Overlay is once it has said, else where the ride wants it. The show/hide
 * toggle greys out while [permissionMissing].
 */
data class TvOverlay(val side: OverlaySide, val visible: Boolean, val permissionMissing: Boolean = false)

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
 * protocol version, sends a state sync of the whole ride (its playlist, steps,
 * where the Telemetry Overlay goes and the current Overlay Frame), the
 * playlist again if it is written later, each move of the overlay, an Overlay
 * Frame on every second of the ride clock, while paused once a second, and at
 * once when the ride pauses or resumes or a Signal Lost changes; Skip video,
 * the video's pause and resume with the ride's, and the ride end; it hears
 * back what YouTube is playing. A stalled link holds the sender back, so the
 * frame sent next is the newest; only what the network had already taken
 * still arrives late. When the link drops it retries with
 * backoff for the rest of the ride and syncs again. The ride never waits for
 * it: with no TV Companion found the ride runs on the Ride Screen alone.
 * Before a ride, wizard step 4 runs a pre-ride [check] that drives the same
 * [status] and overlay permission.
 *
 * Each ride starts with the overlay showing on the side last docked to, kept
 * in [settings]; steps are named with [stepName].
 */
class TvLink(
    private val finder: TvFinder,
    private val settings: RiderSettings,
    private val stepName: (StepKind) -> String,
    private val signalBanner: (SignalState) -> String?,
    private val client: LinkClient = LinkClient(),
    private val retryDelay: (attempt: Int) -> Duration = ::exponentialBackoff,
    /** How an Overlay Frame goes out; a test slows or stalls the send here. */
    private val sendFrame: suspend (LinkSession, HubMessage.OverlayFrame) -> Unit = { session, frame -> session.send(frame) },
) {
    private val _status = MutableStateFlow(TvStatus.NotFound)
    val status: StateFlow<TvStatus> = _status.asStateFlow()

    private val _playlistStatus = MutableStateFlow<PlaylistStatus?>(null)

    /** Whether the TV Companion has the ride's playlist playing, as it last said; null when it hasn't said. */
    val playlistStatus: StateFlow<PlaylistStatus?> = _playlistStatus.asStateFlow()

    private val _nowPlaying = MutableSharedFlow<TvMessage.NowPlaying>(extraBufferCapacity = NOW_PLAYING_BUFFER)

    /** What the TV Companion says YouTube is playing, each time it says so during a ride, for Watch Progress. */
    val nowPlaying: SharedFlow<TvMessage.NowPlaying> = _nowPlaying.asSharedFlow()

    /** Where the ride wants the Telemetry Overlay, as the rider last placed it. */
    private val placement = MutableStateFlow(OverlayPlacement())

    /** What the TV Companion last said it shows of the overlay; null when it hasn't said. */
    private val tvOverlay = MutableStateFlow<OverlayStatus?>(null)

    /** What the Ride Screen's overlay pad shows. */
    val overlay: Flow<TvOverlay> = combine(placement, tvOverlay) { wanted, shown ->
        if (shown == null) {
            TvOverlay(wanted.side, wanted.visible)
        } else {
            TvOverlay(shown.side, shown.visible, permissionMissing = !shown.permissionGranted)
        }
    }

    /** The rider's presses of Skip video, for whichever link is up; dropped while none is. */
    private val skips = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Has YouTube's TV app move on to the next video of the playlist; a no-op while the TV isn't reached. */
    fun skipVideo() {
        skips.tryEmit(Unit)
    }

    /** Docks the Telemetry Overlay to [side] for the rest of the ride, and every ride after it. */
    fun dock(side: OverlaySide) = placement.update { it.copy(side = side) }

    /** Shows the Telemetry Overlay if hidden, hides it if showing. */
    fun toggleOverlay() = placement.update { it.copy(visible = !it.visible) }

    /**
     * The pre-ride check, while wizard step 4 is on screen: finds the TV
     * Companion, says hello and holds that connection open, sending nothing
     * else, so [status] and the overlay permission say how the TV stands and
     * the TV draws nothing. Retries as a ride does, stops at a protocol
     * mismatch, and runs until cancelled, which closes the connection.
     */
    suspend fun check() {
        try {
            connectToWhicheverTvIsFound(::holdWhileConnected)
            // A finder that stops looking leaves the last word, Update the TV Companion included, until step 4 closes.
            awaitCancellation()
        } finally {
            _status.value = TvStatus.NotFound
        }
    }

    /** Holds the check's hello-only [session] open until it drops, hearing what the TV says it shows. */
    private suspend fun holdWhileConnected(session: LinkSession) {
        _status.value = TvStatus.Connected
        try {
            coroutineScope {
                val hearing = launch { session.status.collect { tvOverlay.value = it?.overlay } }
                session.awaitClosed()
                hearing.cancel()
            }
        } finally {
            _status.value = TvStatus.NotFound
            tvOverlay.value = null
            withContext(NonCancellable) { runCatching { session.close() } }
        }
    }

    /** Sends each ride in [states] to the TV Companion, until cancelled. */
    suspend fun follow(states: Flow<RideHubState?>) {
        states
            .map { it as? RideHubState.Riding }
            .distinctUntilChanged()
            .collectLatest { ride ->
                _status.value = TvStatus.NotFound
                if (ride != null) follow(ride)
            }
    }

    /** Whether the ride's video has been paused, on any link, so a link made after the rider resumes plays it on. */
    private var videoPausedThisRide = false

    /** Places the overlay where the last ride left it, remembers each side it moves to, and sends [ride] to the TV. */
    private suspend fun follow(ride: RideHubState.Riding) = coroutineScope {
        videoPausedThisRide = false
        placement.value = OverlayPlacement(settings.lastOverlaySide.first(), visible = true)
        launch {
            placement.map { it.side }.distinctUntilChanged().drop(1).collect { settings.setLastOverlaySide(it) }
        }
        connectToWhicheverTvIsFound { sendWhileConnected(ride, it) }
    }

    /**
     * Keeps a link to whichever TV Companion is found, running [whileConnected]
     * on each connection, until cancelled or the finder stops looking.
     */
    private suspend fun connectToWhicheverTvIsFound(whileConnected: suspend (LinkSession) -> Unit) {
        finder.find().collectLatest { address ->
            _status.value = TvStatus.NotFound
            if (address != null) keepConnected(address, whileConnected)
        }
    }

    /**
     * Keeps a link to the TV Companion at [address], running [whileConnected]
     * on each connection, until cancelled or the TV Companion turns out to
     * speak another protocol version. When the link can't be made or drops,
     * tries again after [retryDelay] (backing off while it keeps failing); in
     * a ride each connection starts with a full state sync. A link that held
     * for [STABLE_LINK] starts the backoff over; one that drops sooner keeps
     * backing off, so a TV that accepts and drops again isn't retried every
     * second all ride.
     */
    private suspend fun keepConnected(address: TvAddress, whileConnected: suspend (LinkSession) -> Unit) {
        var failures = 0
        while (true) {
            val handshake = ignoringLinkFailures { client.connect(address.host, address.port) }
            when (handshake) {
                null -> delay(retryDelay(failures++))
                is Handshake.Mismatch -> {
                    _status.value = TvStatus.UpdateNeeded
                    return
                }
                is Handshake.Connected -> {
                    val connectedFor = measureTime { whileConnected(handshake.session) }
                    if (connectedFor >= STABLE_LINK) failures = 0
                    delay(retryDelay(failures++))
                }
            }
        }
    }

    private suspend fun sendWhileConnected(ride: RideHubState.Riding, session: LinkSession) {
        _status.value = TvStatus.Connected
        try {
            // When the link drops, the ride carries on without the TV.
            ignoringLinkFailures { sendFrames(ride, session) }
        } finally {
            _status.value = TvStatus.NotFound
            _playlistStatus.value = null
            tvOverlay.value = null
            endRide(session)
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
            var sentPlacement = placement.value
            val syncSignal = riding.ride.recorder.signal.value
            val syncFrame = overlayFrame(riding.ride, stepName, signalBanner)
            session.send(HubMessage.StateSync(sentPlaylist, overlaySteps(riding.ride), sentPlacement, syncFrame))
            launch {
                placement.collect {
                    if (it != sentPlacement) {
                        sentPlacement = it
                        session.send(HubMessage.PlaceOverlay(it))
                    }
                }
            }
            launch {
                riding.playlist.collect { playlist ->
                    val id = playlist.readyId()
                    if (id != null && id != sentPlaylist) {
                        sentPlaylist = id
                        session.send(HubMessage.OpenPlaylist(id))
                    }
                }
            }
            launch { session.nowPlaying.collect(_nowPlaying::emit) }
            launch { skips.collect { session.send(HubMessage.SkipVideo) } }
            launch {
                // The video pauses and resumes with the ride. A TV joining a paused ride pauses at once,
                // and one rejoining after any pause plays on, in case the ride resumed while the link was down.
                var sent: Boolean? = null
                riding.ride.recorder.paused.collect { paused ->
                    val joining = sent == null
                    if (paused != sent && (!joining || paused || videoPausedThisRide)) {
                        if (paused) videoPausedThisRide = true
                        session.send(if (paused) HubMessage.PauseVideo else HubMessage.ResumeVideo)
                    }
                    sent = paused
                }
            }
            launch {
                session.status.collect {
                    _playlistStatus.value = it?.playlist
                    tvOverlay.value = it?.overlay
                }
            }
            sendOverlayFrames(riding.ride, session, syncFrame, syncSignal)
        }
        session.awaitClosed()
        sending.cancel()
    }

    /**
     * Sends an Overlay Frame on every second of the ride clock, once a second
     * while paused, and at once when the ride pauses or resumes or a Signal
     * Lost changes; anything already newer than the state sync's [syncFrame]
     * and [syncSignal] is sent straight away.
     */
    private fun CoroutineScope.sendOverlayFrames(
        ride: RideInProgress,
        session: LinkSession,
        syncFrame: HubMessage.OverlayFrame,
        syncSignal: SignalState,
    ) {
        // Conflated, so a slow send is followed by one frame of the newest numbers, not a backlog.
        val triggers = Channel<Unit>(Channel.CONFLATED)
        launch {
            ride.recorder.secondsRidden.dropWhile { it == syncFrame.elapsedSeconds }.collect { triggers.trySend(Unit) }
        }
        launch {
            var first = true
            ride.recorder.paused.collectLatest { paused ->
                if (!first || paused != syncFrame.paused) triggers.trySend(Unit)
                first = false
                if (paused) {
                    while (true) {
                        delay(FRAME_INTERVAL)
                        triggers.trySend(Unit)
                    }
                }
            }
        }
        launch { ride.recorder.signal.dropWhile { it == syncSignal }.collect { triggers.trySend(Unit) } }
        launch {
            for (trigger in triggers) {
                // On the main thread a trigger arrives half-way through the ride's change, say a Signal
                // Lost with the lost device's numbers still up: let the change finish before reading it.
                yield()
                sendFrame(session, overlayFrame(ride, stepName, signalBanner))
            }
        }
    }

    private fun RidePlaylist.readyId(): String? = (this as? RidePlaylist.Ready)?.playlistId

    /** Tells the TV Companion the ride is over, so it hides the overlay, and closes the link. */
    private suspend fun endRide(session: LinkSession) = withContext(NonCancellable) {
        // The TV Companion closes the link once it has the ride end. Closing this end first can tear the
        // connection down before the ride end is written, so a TV that never answers is closed on only after END_TIMEOUT.
        withTimeoutOrNull(END_TIMEOUT) {
            runCatching {
                session.send(HubMessage.RideEnded)
                session.awaitClosed()
            }
        }
        runCatching { session.close() }
    }

    private companion object {
        val FRAME_INTERVAL = 1.seconds
        val END_TIMEOUT = 2.seconds
        val STABLE_LINK = 10.seconds
        const val NOW_PLAYING_BUFFER = 8
    }
}

/** 1 s after the first failure, doubling up to 15 s, so a TV that is off isn't hammered all ride. */
private fun exponentialBackoff(attempt: Int): Duration = minOf(1.seconds * 2.0.pow(attempt.coerceAtMost(4)), 15.seconds)
