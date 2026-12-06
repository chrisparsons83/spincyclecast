package com.spincyclecast.tv

import com.spincyclecast.shared.HubMessage
import com.spincyclecast.shared.OverlayPlacement
import com.spincyclecast.shared.OverlaySide
import com.spincyclecast.shared.OverlayStatus
import com.spincyclecast.shared.OverlayStep
import com.spincyclecast.shared.PlaylistStatus
import com.spincyclecast.shared.TvMessage
import com.spincyclecast.shared.link.LinkServer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The tag the TV Companion logs under: `adb logcat -s TvCompanion`. */
const val LOG_TAG = "TvCompanion"

/** What the Telemetry Overlay shows. */
sealed interface TelemetryOverlay {
    data object Hidden : TelemetryOverlay

    /**
     * The four cards docked to [side], drawn from the latest [frame], with
     * the Workout's [steps] for the Step card's mini profile (none for a Free
     * Ride). Until the first frame arrives every number shows no value.
     */
    data class Showing(
        val side: OverlaySide,
        val steps: List<OverlayStep>,
        val frame: HubMessage.OverlayFrame,
    ) : TelemetryOverlay
}

/**
 * The TV Companion's link to the Ride Hub and what the TV shows because of it.
 * It runs no ride logic: the overlay shows from ride start to ride end,
 * docked and shown or hidden as the Ride Hub says, with exactly what the
 * latest Overlay Frame carries, and the ride's playlist plays in YouTube's TV
 * app through [player]. Nothing is drawn without the overlay permission,
 * which [overlayPermission] checks afresh each time. Every change is reported
 * back to the Ride Hub as a status.
 */
class TvCompanion(
    private val player: YouTubePlayer,
    private val overlayPermission: () -> Boolean,
) {
    private val _overlay = MutableStateFlow<TelemetryOverlay>(TelemetryOverlay.Hidden)
    val overlay: StateFlow<TelemetryOverlay> = _overlay.asStateFlow()

    private val link = LinkServer(onMessage = ::onMessage)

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
    )

    /** Listens for the Ride Hub on any free port; returns the port it listens on. */
    suspend fun start(): Int = link.start()

    fun stop() = link.stop()

    private suspend fun onMessage(message: HubMessage) {
        when (message) {
            is HubMessage.RideStarted -> {
                ride = Ride(message.overlay, message.steps)
                playlist = open(message.playlistId)
                report()
            }
            is HubMessage.OpenPlaylist -> {
                playlist = open(message.playlistId)
                report()
            }
            is HubMessage.PlaceOverlay -> {
                ride = ride?.copy(placement = message.overlay) ?: return
                report()
            }
            is HubMessage.OverlayFrame -> {
                ride = ride?.copy(frame = message) ?: return
                // The permission can be granted or revoked mid-ride.
                report(onlyIfChanged = true)
            }
            HubMessage.RideEnded -> {
                ride = null
                draw()
            }
            // The link answers the hello itself.
            is HubMessage.Hello -> Unit
        }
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

    /** Updates the overlay from the ride; returns whether the overlay permission is granted. */
    private fun draw(): Boolean {
        val permission = overlayPermission()
        val ride = ride
        _overlay.value = if (ride != null && ride.placement.visible && permission) {
            TelemetryOverlay.Showing(ride.placement.side, ride.steps, ride.frame)
        } else {
            TelemetryOverlay.Hidden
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
