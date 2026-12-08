package com.spincyclecast.tv

import com.spincyclecast.shared.HubMessage
import com.spincyclecast.shared.OverlayPlacement
import com.spincyclecast.shared.OverlaySide
import com.spincyclecast.shared.OverlayStatus
import com.spincyclecast.shared.OverlayStep
import com.spincyclecast.shared.PlaylistStatus
import com.spincyclecast.shared.TvMessage
import com.spincyclecast.shared.link.LinkServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/** The tag the TV Companion logs under: `adb logcat -s TvCompanion`. */
const val LOG_TAG = "TvCompanion"

/** What the Telemetry Overlay shows. */
sealed interface TelemetryOverlay {
    data object Hidden : TelemetryOverlay

    /**
     * The four cards docked to [side], drawn from the latest [frame], with
     * the Workout's [steps] for the Step card's mini profile (none for a Free
     * Ride). Until the first frame arrives every number shows no value. While
     * [disconnected], no frame has come for a few seconds: the cards dim and
     * say the phone is disconnected.
     */
    data class Showing(
        val side: OverlaySide,
        val steps: List<OverlayStep>,
        val frame: HubMessage.OverlayFrame,
        val disconnected: Boolean = false,
    ) : TelemetryOverlay
}

/**
 * The Signal Lost bar on the TV, worded by the Ride Hub. It shows whether or
 * not the Telemetry Overlay does; [lost] is false for the "back" messages.
 */
data class OverlayBanner(val text: String, val lost: Boolean)

/**
 * The TV Companion's link to the Ride Hub and what the TV shows because of it.
 * It runs no ride logic: the overlay shows from ride start to ride end,
 * docked and shown or hidden as the Ride Hub says, with exactly what the
 * latest Overlay Frame carries, and the ride's playlist plays in YouTube's TV
 * app through [player]. While a ride is under way, YouTube's media session
 * is read every [pollEvery] and what it plays goes to the Ride Hub on every
 * video change and every [nowPlayingEvery]; the Ride Hub's skip, pause and
 * resume reach the video through the session. Nothing is drawn without the overlay permission,
 * which [overlayPermission] checks afresh each time. Every change is reported
 * back to the Ride Hub as a status, and so is how things stand when a Ride Hub
 * says hello, ride or not.
 */
class TvCompanion(
    private val player: YouTubePlayer,
    private val overlayPermission: () -> Boolean,
    /** How long without a frame before the overlay dims. */
    private val dimAfter: Duration = 3.seconds,
    /** How long without a frame before the overlay hides. */
    private val hideAfter: Duration = 60.seconds,
    /** How often YouTube's media session is read: it says nothing during steady playback. */
    private val pollEvery: Duration = 1.seconds,
    /** How often what is playing goes to the Ride Hub between video changes. */
    private val nowPlayingEvery: Duration = 10.seconds,
) {
    private val _overlay = MutableStateFlow<TelemetryOverlay>(TelemetryOverlay.Hidden)
    val overlay: StateFlow<TelemetryOverlay> = _overlay.asStateFlow()

    private val _banner = MutableStateFlow<OverlayBanner?>(null)

    /** The Signal Lost bar: drawn on its own, so it shows with the overlay hidden. */
    val banner: StateFlow<OverlayBanner?> = _banner.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Keeps a message and the frame watchdog from changing the ride at once. */
    private val changing = Mutex()

    /** Dims, then hides, the overlay when frames stop; re-armed by each frame. */
    private var watchdog: Job? = null

    /** Reads YouTube's media session while a ride is under way. */
    private var sessionWatch: Job? = null

    /**
     * Whether the Ride Hub has the video paused with the ride, so a video
     * that starts anyway (a pause lost while YouTube recreated its session
     * at a video change) is paused at the next poll.
     */
    @Volatile
    private var videoPaused = false

    private val link = LinkServer(onMessage = ::onMessage, onHello = ::onHello)

    /** The playlist YouTube's TV app was last opened on, so a Ride Hub joining late doesn't restart it. */
    private var playing: String? = null

    /** The ride under way: what the Ride Hub asks the overlay to show; null between rides. */
    private var ride: Ride? = null

    private var playlist = PlaylistStatus.None

    /** The status last sent, so a frame reports only when what the TV shows has changed. */
    private var reported: TvMessage.Status? = null

    private data class Ride(
        val placement: OverlayPlacement,
        val steps: List<OverlayStep>,
        val frame: HubMessage.OverlayFrame = HubMessage.OverlayFrame(),
        /** How long ago the Ride Hub last sent a frame. */
        val silence: Silence = Silence.None,
    )

    private enum class Silence { None, Dim, Hide }

    /** Listens for the Ride Hub on any free port; returns the port it listens on. */
    suspend fun start(): Int = link.start()

    fun stop() {
        link.stop()
        scope.cancel()
    }

    private suspend fun onMessage(message: HubMessage) = changing.withLock {
        when (message) {
            is HubMessage.StateSync -> {
                ride = Ride(message.overlay, message.steps, message.frame)
                // A paused ride's sync is followed by PauseVideo.
                videoPaused = false
                watchFrames()
                playlist = open(message.playlistId)
                report()
                watchSession()
            }
            is HubMessage.OpenPlaylist -> {
                playlist = open(message.playlistId)
                report()
            }
            is HubMessage.PlaceOverlay -> {
                ride = ride?.copy(placement = message.overlay) ?: return@withLock
                report()
            }
            is HubMessage.OverlayFrame -> {
                ride = ride?.copy(frame = message, silence = Silence.None) ?: return@withLock
                watchFrames()
                // The permission can be granted or revoked mid-ride.
                report(onlyIfChanged = true)
            }
            HubMessage.RideEnded -> {
                ride = null
                // The video plays on, but the next Ride Hub to say hello isn't told this ride's playlist opened.
                playlist = PlaylistStatus.None
                videoPaused = false
                watchdog?.cancel()
                sessionWatch?.cancel()
                draw()
            }
            HubMessage.SkipVideo -> player.skipToNext()
            HubMessage.PauseVideo -> {
                videoPaused = true
                player.pause()
            }
            HubMessage.ResumeVideo -> {
                videoPaused = false
                player.play()
            }
            // The link answers the hello itself.
            is HubMessage.Hello -> Unit
        }
    }

    /**
     * Tells a Ride Hub that has just said hello what the TV shows, so it
     * learns about the overlay permission before a ride; draws nothing new.
     */
    private suspend fun onHello() = changing.withLock { report() }

    /** Starts the wait for the next frame: after [dimAfter] the overlay dims, after [hideAfter] it hides. */
    private fun watchFrames() {
        watchdog?.cancel()
        watchdog = scope.launch {
            delay(dimAfter)
            fallSilent(Silence.Dim)
            delay(hideAfter - dimAfter)
            fallSilent(Silence.Hide)
        }
    }

    /**
     * Reads YouTube's media session every [pollEvery] for the rest of the
     * ride, and tells the Ride Hub what plays whenever the video changes and
     * every [nowPlayingEvery] between; when the video changes, where the
     * last one got to goes first, so its end isn't lost to the gap between
     * reports. The session is recreated on each video change, so the moments
     * with no session, or with a blank title, are skipped rather than taken
     * for a new video. A video playing while the ride is paused is paused.
     * Restarted by each state sync, so a Ride Hub that joins hears at once.
     */
    private fun watchSession() {
        sessionWatch?.cancel()
        sessionWatch = scope.launch {
            var reported: MediaSessionState? = null
            var latest: MediaSessionState? = null
            var reportedAt = TimeSource.Monotonic.markNow()
            while (true) {
                val read = player.session()
                if (videoPaused && read?.playing == true) player.pause()
                val session = read?.takeIf { it.title.isNotBlank() }
                if (session != null) {
                    val changed = reported?.sameVideo(session) != true
                    if (changed && latest != null && latest != reported) link.send(latest.toNowPlaying())
                    if (changed || reportedAt.elapsedNow() >= nowPlayingEvery) {
                        link.send(session.toNowPlaying())
                        reported = session
                        reportedAt = TimeSource.Monotonic.markNow()
                    }
                    latest = session
                }
                delay(pollEvery)
            }
        }
    }

    private fun MediaSessionState.toNowPlaying() = TvMessage.NowPlaying(
        title = title,
        channel = channel,
        positionSeconds = (positionMillis / 1000).toInt(),
        durationSeconds = (durationMillis / 1000).toInt(),
    )

    private suspend fun fallSilent(silence: Silence) = changing.withLock {
        ride = ride?.copy(silence = silence) ?: return@withLock
        draw()
    }

    /**
     * Draws what the ride asks for and tells the Ride Hub what the TV now
     * shows; with [onlyIfChanged], only when that differs from the last status.
     */
    private suspend fun report(onlyIfChanged: Boolean = false) {
        val permission = draw()
        val placement = ride?.placement ?: OverlayPlacement()
        val shown = _overlay.value is TelemetryOverlay.Showing
        val status = TvMessage.Status(playlist, OverlayStatus(permission, placement.side, visible = shown))
        if (onlyIfChanged && status == reported) return
        reported = status
        link.send(status)
    }

    /** Updates the overlay and the banner from the ride; returns whether the overlay permission is granted. */
    private fun draw(): Boolean {
        val permission = overlayPermission()
        val ride = ride
        _overlay.value = if (ride != null && ride.placement.visible && permission && ride.silence != Silence.Hide) {
            TelemetryOverlay.Showing(ride.placement.side, ride.steps, ride.frame, disconnected = ride.silence == Silence.Dim)
        } else {
            TelemetryOverlay.Hidden
        }
        _banner.value = ride?.takeIf { permission && it.silence == Silence.None }?.frame?.banner?.let {
            OverlayBanner(it, lost = ride.frame.bikeLost || ride.frame.heartRateLost)
        }
        return permission
    }

    /** Opens [playlistId] unless it is already playing. */
    private fun open(playlistId: String?): PlaylistStatus = when {
        playlistId == null -> PlaylistStatus.None
        playlistId == playing -> PlaylistStatus.Opened
        player.open(playlistId) -> {
            playing = playlistId
            PlaylistStatus.Opened
        }
        else -> PlaylistStatus.Failed
    }
}
