package com.spincyclecast.hub.ride

import com.spincyclecast.hub.storage.Sample
import com.spincyclecast.hub.telemetry.BikeReading
import com.spincyclecast.hub.telemetry.ConnectionChange
import com.spincyclecast.hub.telemetry.ConnectionState
import com.spincyclecast.hub.telemetry.HrReading
import com.spincyclecast.hub.telemetry.MonotonicClock
import com.spincyclecast.hub.telemetry.TelemetryDevice
import com.spincyclecast.hub.telemetry.TelemetryEvent
import com.spincyclecast.hub.telemetry.TelemetrySource
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Turns a Telemetry Source's readings into one Sample per second of riding.
 *
 * The Sample for a second holds the latest value of each field received by the
 * end of that second; a value older than [STALE_AFTER], or from a device that
 * has disconnected, is left empty.
 */
class RideRecorder(private val source: TelemetrySource, private val clock: MonotonicClock) {

    private val _secondsRidden = MutableStateFlow(0)

    /** Seconds recorded so far: the ride's elapsed time. */
    val secondsRidden: StateFlow<Int> = _secondsRidden.asStateFlow()

    private val _live = MutableStateFlow(LiveNumbers())

    /** The latest numbers, for the Ride Screen. */
    val live: StateFlow<LiveNumbers> = _live.asStateFlow()

    private var bike: BikeReading? = null
    private var hr: HrReading? = null

    /** Plays the Telemetry Source and hands each second's Sample to [write], until cancelled. */
    suspend fun record(rideId: Long, write: suspend (Sample) -> Unit): Unit = coroutineScope {
        val startedAt = clock.now()
        launch { source.events.collect(::onEvent) }
        var second = 0
        while (true) {
            delay(startedAt + (second + 1).seconds - clock.now())
            write(sample(rideId, second, clock.now()))
            second++
            _secondsRidden.value = second
        }
    }

    private fun onEvent(event: TelemetryEvent) {
        val live = _live.value
        _live.value = when (event) {
            is BikeReading -> {
                bike = event
                live.copy(watts = event.watts, cadenceRpm = event.cadenceRpm, resistance = event.resistance)
            }
            is HrReading -> {
                hr = event
                live.copy(heartRateBpm = event.bpm)
            }
            is ConnectionChange -> {
                val connected = event.state == ConnectionState.Connected
                when (event.device) {
                    TelemetryDevice.Bike ->
                        if (connected) live.copy(bike = event.state)
                        else live.copy(bike = event.state, watts = null, cadenceRpm = null, resistance = null)
                            .also { bike = null }
                    TelemetryDevice.HrStrap ->
                        if (connected) live.copy(hrStrap = event.state)
                        else live.copy(hrStrap = event.state, heartRateBpm = null).also { hr = null }
                }
            }
        }
    }

    private fun sample(rideId: Long, second: Int, now: Duration): Sample {
        val bike = bike?.takeIf { now - it.at <= STALE_AFTER }
        val hr = hr?.takeIf { now - it.at <= STALE_AFTER }
        return Sample(
            rideId = rideId,
            secondOffset = second,
            watts = bike?.watts,
            cadenceRpm = bike?.cadenceRpm,
            resistance = bike?.resistance,
            heartRateBpm = hr?.bpm,
        )
    }

    private companion object {
        val STALE_AFTER = 3.seconds
    }
}
