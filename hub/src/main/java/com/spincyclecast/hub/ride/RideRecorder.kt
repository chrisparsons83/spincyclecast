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
import kotlin.math.ceil
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * Turns a Telemetry Source's readings into one Sample per second of riding.
 *
 * The Sample for a second holds the latest value of each field received by the
 * end of that second; a value older than [STALE_AFTER], or from a device that
 * has disconnected, is left empty. The same rule decides when a source is
 * Signal Lost: after about 3 s without a fresh value, the rider is warned and
 * that source's live numbers are cleared.
 *
 * The bike is essential, so a bike Signal Lost that lasts [AUTO_PAUSE_AFTER]
 * stops the ride clock as a normal pause and it comes back on its own when the
 * bike returns. The HR Strap only warns; the ride carries on without it.
 *
 * The ride clock can also be paused by the rider: while paused the clock stops
 * and no Samples are written, and resuming picks up where it stopped.
 */
class RideRecorder(
    private val source: TelemetrySource,
    private val clock: MonotonicClock,
    private val alerter: RideAlerter = NoRideAlerter,
) {

    private val _secondsRidden = MutableStateFlow(0)

    /** Seconds recorded so far: the ride's elapsed time. */
    val secondsRidden: StateFlow<Int> = _secondsRidden.asStateFlow()

    private val _live = MutableStateFlow(LiveNumbers())

    /** The latest numbers, for the Ride Screen. */
    val live: StateFlow<LiveNumbers> = _live.asStateFlow()

    private val _paused = MutableStateFlow(false)

    /** True while the ride clock is stopped, by the rider or by a bike auto-pause. */
    val paused: StateFlow<Boolean> = _paused.asStateFlow()

    private val _signal = MutableStateFlow(SignalState())

    /** Which sources are Signal Lost, the bike's auto-pause countdown, and the "back" messages. */
    val signal: StateFlow<SignalState> = _signal.asStateFlow()

    private var pausedAt: Duration? = null
    private var pausedTotal: Duration = Duration.ZERO

    private var bike: BikeReading? = null
    private var hr: HrReading? = null
    private var bikeConnection = ConnectionState.Disconnected
    private var hrConnection = ConnectionState.Disconnected
    private var bikeSeen = false
    private var hrSeen = false
    private var bikeSeenAt: Duration? = null
    private var hrSeenAt: Duration? = null

    private var autoPaused = false
    private var bikeAutoPauseHandled = false
    private var bikeLostSince: Duration? = null
    private var bikeBackUntil: Duration? = null
    private var hrBackUntil: Duration? = null

    /** Stops the ride clock; no Samples are written until [resume]. */
    fun pause() {
        if (pausedAt != null) return
        pausedAt = clock.now()
        _paused.value = true
    }

    /** Restarts the ride clock where it stopped, cancelling a bike auto-pause. */
    fun resume() {
        val wasAutoPaused = autoPaused
        resumeClock()
        if (wasAutoPaused) {
            autoPaused = false
            // The rider chose to ride on: don't pause again until the bike comes back and goes again.
            bikeAutoPauseHandled = true
            _signal.value = _signal.value.copy(autoPaused = false, bikeAutoPauseInSeconds = null)
        }
    }

    /**
     * Plays the Telemetry Source and hands each second's Sample to [write], until
     * cancelled. [onAutoPause] and [onAutoResume] store the bike auto-pause as a
     * normal Pause, before the clock stops and after it restarts.
     */
    suspend fun record(
        rideId: Long,
        onAutoPause: suspend () -> Unit = {},
        onAutoResume: suspend () -> Unit = {},
        write: suspend (Sample) -> Unit,
    ): Unit = coroutineScope {
        val startedAt = clock.now()
        launch { source.events.collect(::onEvent) }
        launch { monitorSignals(onAutoPause, onAutoResume) }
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
        when (event) {
            is BikeReading -> {
                bike = event
                bikeSeen = true
                bikeSeenAt = event.at
            }
            is HrReading -> {
                hr = event
                hrSeen = true
                hrSeenAt = event.at
            }
            is ConnectionChange -> {
                val connected = event.state == ConnectionState.Connected
                when (event.device) {
                    TelemetryDevice.Bike -> {
                        bikeConnection = event.state
                        if (connected) {
                            bikeSeen = true
                            bikeSeenAt = event.at
                        } else {
                            bike = null
                        }
                    }
                    TelemetryDevice.HrStrap -> {
                        hrConnection = event.state
                        if (connected) {
                            hrSeen = true
                            hrSeenAt = event.at
                        } else {
                            hr = null
                        }
                    }
                }
            }
        }
        updateLive()
    }

    /** Checks both sources and the bike's auto-pause on every tick of the ride clock. */
    private suspend fun monitorSignals(
        onAutoPause: suspend () -> Unit,
        onAutoResume: suspend () -> Unit,
    ) {
        while (true) {
            checkSignals(onAutoPause, onAutoResume)
            delay(SIGNAL_CHECK_INTERVAL)
        }
    }

    private suspend fun checkSignals(
        onAutoPause: suspend () -> Unit,
        onAutoResume: suspend () -> Unit,
    ) {
        val now = clock.now()
        val bikeLost = isBikeLost(now)
        val hrLost = isHrStrapLost(now)
        val previous = _signal.value

        var bikeBack = previous.bikeBack
        var hrBack = previous.hrStrapBack
        if (bikeLost) {
            bikeBack = false
        } else if (previous.bikeLost) {
            bikeBack = true
            bikeBackUntil = now + BACK_VISIBLE_FOR
        } else if (bikeBack && now >= (bikeBackUntil ?: now)) {
            bikeBack = false
        }
        if (hrLost) {
            hrBack = false
        } else if (previous.hrStrapLost) {
            hrBack = true
            hrBackUntil = now + BACK_VISIBLE_FOR
        } else if (hrBack && now >= (hrBackUntil ?: now)) {
            hrBack = false
        }

        var countdown: Int? = null
        if (bikeLost) {
            if (!_paused.value && !bikeAutoPauseHandled) {
                val lostSince = bikeLostSince ?: now
                bikeLostSince = lostSince
                val remaining = AUTO_PAUSE_AFTER - (now - lostSince)
                if (remaining <= Duration.ZERO) {
                    bikeAutoPauseHandled = true
                    autoPaused = true
                    onAutoPause()
                    pause()
                } else {
                    countdown = ceil(remaining.inWholeMilliseconds / 1000.0).toInt()
                }
            } else if (_paused.value && !autoPaused) {
                // The rider paused during the countdown, so it is their pause now.
                bikeLostSince = null
            }
        } else {
            bikeLostSince = null
            if (autoPaused) {
                autoPaused = false
                onAutoResume()
                resumeClock()
            }
            bikeAutoPauseHandled = false
        }

        _signal.value = SignalState(
            bikeLost = bikeLost,
            hrStrapLost = hrLost,
            bikeAutoPauseInSeconds = countdown,
            autoPaused = autoPaused,
            bikeBack = bikeBack,
            hrStrapBack = hrBack,
        )
        updateLive()

        val newlyLost = buildSet {
            if (bikeLost && !previous.bikeLost) add(TelemetryDevice.Bike)
            if (hrLost && !previous.hrStrapLost) add(TelemetryDevice.HrStrap)
        }
        if (newlyLost.isNotEmpty()) runCatching { alerter.signalLost(newlyLost) }
    }

    private fun isBikeLost(now: Duration): Boolean {
        if (!bikeSeen) return false
        if (bikeConnection != ConnectionState.Connected) return true
        return now - (bikeSeenAt ?: now) > STALE_AFTER
    }

    private fun isHrStrapLost(now: Duration): Boolean {
        if (!hrSeen) return false
        if (hrConnection != ConnectionState.Connected) return true
        return now - (hrSeenAt ?: now) > STALE_AFTER
    }

    /** Restarts the ride clock where it stopped, without touching the rider's auto-pause choice. */
    private fun resumeClock() {
        val pausedAt = pausedAt ?: return
        pausedTotal += clock.now() - pausedAt
        this.pausedAt = null
        _paused.value = false
    }

    private fun updateLive() {
        val now = clock.now()
        val bikeLost = isBikeLost(now)
        val hrLost = isHrStrapLost(now)
        _live.value = LiveNumbers(
            watts = if (bikeLost) null else bike?.watts,
            cadenceRpm = if (bikeLost) null else bike?.cadenceRpm,
            resistance = if (bikeLost) null else bike?.resistance,
            heartRateBpm = if (hrLost) null else hr?.bpm,
            bike = bikeConnection,
            hrStrap = hrConnection,
        )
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
        val AUTO_PAUSE_AFTER = 10.seconds
        val BACK_VISIBLE_FOR = 3.seconds
        val SIGNAL_CHECK_INTERVAL = 100.milliseconds
    }
}
