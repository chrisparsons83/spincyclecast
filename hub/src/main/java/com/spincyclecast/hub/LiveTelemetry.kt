package com.spincyclecast.hub

import com.spincyclecast.hub.telemetry.BikeReading
import com.spincyclecast.hub.telemetry.ConnectionChange
import com.spincyclecast.hub.telemetry.ConnectionState
import com.spincyclecast.hub.telemetry.HrReading
import com.spincyclecast.hub.telemetry.TelemetryDevice
import com.spincyclecast.hub.telemetry.TelemetryEvent
import com.spincyclecast.hub.telemetry.TelemetrySource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.flow.stateIn

/** The live numbers the Ride Hub shows; null where there is nothing to show. */
data class LiveNumbers(
    val watts: Int? = null,
    val cadenceRpm: Double? = null,
    val resistance: Int? = null,
    val heartRateBpm: Int? = null,
    val bike: ConnectionState = ConnectionState.Disconnected,
    val hrStrap: ConnectionState = ConnectionState.Disconnected,
)

/** Follows a Telemetry Source and keeps the latest [LiveNumbers]. */
class LiveTelemetry(source: TelemetrySource, scope: CoroutineScope) {

    val numbers: StateFlow<LiveNumbers> = source.events
        .runningFold(LiveNumbers(), ::apply)
        .stateIn(scope, SharingStarted.Eagerly, LiveNumbers())

    private fun apply(numbers: LiveNumbers, event: TelemetryEvent): LiveNumbers = when (event) {
        is BikeReading -> numbers.copy(watts = event.watts, cadenceRpm = event.cadenceRpm, resistance = event.resistance)
        is HrReading -> numbers.copy(heartRateBpm = event.bpm)
        is ConnectionChange -> {
            val connected = event.state == ConnectionState.Connected
            when (event.device) {
                TelemetryDevice.Bike ->
                    if (connected) numbers.copy(bike = event.state)
                    else numbers.copy(bike = event.state, watts = null, cadenceRpm = null, resistance = null)
                TelemetryDevice.HrStrap ->
                    if (connected) numbers.copy(hrStrap = event.state)
                    else numbers.copy(hrStrap = event.state, heartRateBpm = null)
            }
        }
    }
}
