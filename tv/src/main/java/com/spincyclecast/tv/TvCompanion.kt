package com.spincyclecast.tv

import com.spincyclecast.shared.HubMessage
import com.spincyclecast.shared.PlaylistStatus
import com.spincyclecast.shared.TvMessage
import com.spincyclecast.shared.link.LinkServer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** The tag the TV Companion logs under: `adb logcat -s TvCompanion`. */
const val LOG_TAG = "TvCompanion"

/** What the Telemetry Overlay shows. */
sealed interface TelemetryOverlay {
    data object Hidden : TelemetryOverlay

    /** Showing during a ride, with the latest frame's live watts; null when there are none to show. */
    data class Showing(val watts: Int?) : TelemetryOverlay
}

/**
 * The TV Companion's link to the Ride Hub and what the TV shows because of it.
 * It runs no ride logic: the overlay shows from ride start to ride end, with
 * exactly what the latest Overlay Frame carries, and the ride's playlist plays
 * in YouTube's TV app through [player]. Each attempt to open the playlist is
 * reported back to the Ride Hub.
 */
class TvCompanion(private val player: YouTubePlayer) {
    private val _overlay = MutableStateFlow<TelemetryOverlay>(TelemetryOverlay.Hidden)
    val overlay: StateFlow<TelemetryOverlay> = _overlay.asStateFlow()

    private val link = LinkServer(onMessage = ::onMessage)

    /** The playlist YouTube's TV app was last opened on, so a Ride Hub joining late doesn't restart it. */
    private var playing: String? = null

    /** Listens for the Ride Hub on any free port; returns the port it listens on. */
    suspend fun start(): Int = link.start()

    fun stop() = link.stop()

    private suspend fun onMessage(message: HubMessage) {
        when (message) {
            is HubMessage.RideStarted -> {
                _overlay.value = TelemetryOverlay.Showing(watts = null)
                link.send(TvMessage.Status(open(message.playlistId)))
            }
            is HubMessage.OpenPlaylist -> link.send(TvMessage.Status(open(message.playlistId)))
            is HubMessage.OverlayFrame -> _overlay.update { shown ->
                if (shown is TelemetryOverlay.Showing) TelemetryOverlay.Showing(message.watts) else shown
            }
            HubMessage.RideEnded -> _overlay.value = TelemetryOverlay.Hidden
            // The link answers the hello itself.
            is HubMessage.Hello -> Unit
        }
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
