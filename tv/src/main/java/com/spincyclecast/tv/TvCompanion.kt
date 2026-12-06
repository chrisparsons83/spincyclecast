package com.spincyclecast.tv

import com.spincyclecast.shared.HubMessage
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
 * The TV Companion's link to the Ride Hub and what the Telemetry Overlay
 * shows because of it. It runs no ride logic: the overlay shows from ride
 * start to ride end, with exactly what the latest Overlay Frame carries.
 */
class TvCompanion {
    private val _overlay = MutableStateFlow<TelemetryOverlay>(TelemetryOverlay.Hidden)
    val overlay: StateFlow<TelemetryOverlay> = _overlay.asStateFlow()

    private val link = LinkServer(onMessage = ::onMessage)

    /** Listens for the Ride Hub on any free port; returns the port it listens on. */
    suspend fun start(): Int = link.start()

    fun stop() = link.stop()

    private fun onMessage(message: HubMessage) {
        when (message) {
            HubMessage.RideStarted -> _overlay.value = TelemetryOverlay.Showing(watts = null)
            is HubMessage.OverlayFrame -> _overlay.update { shown ->
                if (shown is TelemetryOverlay.Showing) TelemetryOverlay.Showing(message.watts) else shown
            }
            HubMessage.RideEnded -> _overlay.value = TelemetryOverlay.Hidden
            // The link answers the hello itself.
            is HubMessage.Hello -> Unit
        }
    }
}
