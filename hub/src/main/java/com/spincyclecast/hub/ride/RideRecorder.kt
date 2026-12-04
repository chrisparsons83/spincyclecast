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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Turns a Telemetry Source's readings into one Sample per second of riding.
 *
 * The Sample for a second holds the latest value of each field received by the
 * end of that second; a value older than [STALE_AFTER], or from a device that
 * has disconnected, is left empty.
 *
 * The ride clock can be paused: while paused the clock stops and no Samples are
 * written, and resuming picks up where it stopped.
 */
class RideRecorder(private val source: TelemetrySource, private val clock: MonotonicClock) {

    private val _secondsRidden = MutableStateFlow(0)

    /** Seconds recorded so far: the ride's elapsed time. */
    val secondsRidden: StateFlow<Int> = _secondsRidden.asStateFlow()

    private val _live = MutableStateFlow(LiveNumbers())

    /** The latest numbers, for the Ride Screen. */
    val live: StateFlow<LiveNumbers> = _live.asStateFlow()

    private val _paused = MutableStateFlow(false)

    /** True while the rider has paused the ride and the ride clock is stopped. */
    val paused: StateFlow<Boolean> = _paused.asStateFlow()

    private var pausedAt: Duration? = null
    private var pausedTotal: Duration = Duration.ZERO

    private var bike: BikeReading? = null
    private var hr: HrReading? = null

    /** Stops the ride clock; no Samples are written until [resume]. */
    fun pause() {
        if (pausedAt != null) return
        pausedAt = clock.now()
        _paused.value = true
    }

    /** Restarts the ride clock where it stopped. */
    fun resume() {
        val pausedAt = pausedAt ?: return
        pausedTotal += clock.now() - pausedAt
        this.pausedAt = null
        _paused.value = false
    }

    /** Plays the Telemetry Source and hands each second's Sample to [write], until cancelled. */
    suspend fun record(rideId: Long, write: suspend (Sample) -> Unit): Unit = coroutineScope {
        val startedAt = clock.now()
        launch { source.events.collect(::onEvent) }
        var second = 0
        while (true) {
            awaitSecond(startedAt, second + 1)
            write(sample(rideId, second, clock.now()))
            second++
            _secondsRidden.value = second
        }
    }

    /** Waits until [second] seconds have been ridden, ignoring time spent paused. */
    private suspend fun awaitSecond(startedAt: Duration, second: Int) {
        while (true) {
            if (_paused.value) {
                _paused.first { !it }
                continue
            }
            val ridden = clock.now() - startedAt - pausedTotal
            val target = second.seconds
            if (ridden >= target) return
            delay(target - ridden)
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
