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

/** Whether [secondsRidden] has reached the Planned Length; never for a Free Ride, which has none. */
fun reachedPlannedLength(secondsRidden: Int, plannedLengthSeconds: Int?): Boolean =
    plannedLengthSeconds != null && secondsRidden >= plannedLengthSeconds

/**
 * Turns a Telemetry Source's readings into one Sample per second of riding.
 *
 * The Sample for a second holds the latest value of each field received by the
 * end of that second; a value older than [STALE_AFTER], or from a device that
 * has disconnected, is left empty. The same rule decides when a device is
 * Signal Lost: after about 3 s without a fresh value, the rider is warned and
 * that device's live numbers are cleared.
 *
 * The bike is essential, so a bike Signal Lost that lasts [AUTO_PAUSE_AFTER]
 * stops the ride clock as a normal pause and it comes back on its own when the
 * bike returns. The HR Strap only warns; the ride carries on without it.
 *
 * The ride clock can also be paused by the rider: while paused the clock stops
 * and no Samples are written, and resuming picks up where it stopped.
 *
 * A ride with a Planned Length stops recording once that much has been ridden.
 */
class RideRecorder(
    private val source: TelemetrySource,
    private val clock: MonotonicClock,
    private val alerter: RideAlerter = NoRideAlerter,
    /** The offset of the first Sample: the seconds a resumed ride already recorded. */
    private val startingSecond: Int = 0,
    /** How many seconds to record in all; null to record until cancelled, as a Free Ride does. */
    private val plannedLengthSeconds: Int? = null,
) {

    private val _secondsRidden = MutableStateFlow(startingSecond)

    /** Seconds recorded so far: the ride's elapsed time. */
    val secondsRidden: StateFlow<Int> = _secondsRidden.asStateFlow()

    private val _live = MutableStateFlow(LiveNumbers())

    /** The latest numbers, for the Ride Screen. */
    val live: StateFlow<LiveNumbers> = _live.asStateFlow()

    private val _paused = MutableStateFlow(false)

    /** True while the ride clock is stopped, by the rider or by a bike auto-pause. */
    val paused: StateFlow<Boolean> = _paused.asStateFlow()

    private val _signal = MutableStateFlow(SignalState())

    /** Which devices are Signal Lost, the bike's auto-pause countdown, and the "back" messages. */
    val signal: StateFlow<SignalState> = _signal.asStateFlow()

    private var pausedAt: Duration? = null
    private var pausedTotal: Duration = Duration.ZERO

    private var bike: BikeReading? = null
    private var hr: HrReading? = null
    private val bikeSignal = DeviceSignal()
    private val hrSignal = DeviceSignal()

    private var autoPaused = false
    private var bikeAutoPauseHandled = false
    private var bikeLostSince: Duration? = null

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
     * cancelled or the Planned Length has been ridden. [onAutoPause] and
     * [onAutoResume] store the bike auto-pause as a normal Pause, before the
     * clock stops and after it restarts; [onAutoPause] returns false when the
     * rider's own pause got there first.
     */
    suspend fun record(
        rideId: Long,
        onAutoPause: suspend () -> Boolean = { true },
        onAutoResume: suspend () -> Unit = {},
        write: suspend (Sample) -> Unit,
    ): Unit = coroutineScope {
        val startedAt = clock.now()
        val listening = launch { source.events.collect(::onEvent) }
        val monitoring = launch { monitorSignals(onAutoPause, onAutoResume) }
        var second = startingSecond
        while (!reachedPlannedLength(second, plannedLengthSeconds)) {
            awaitSecond(startedAt, second - startingSecond + 1)
            write(sample(rideId, second, clock.now()))
            second++
            _secondsRidden.value = second
        }
        listening.cancel()
        monitoring.cancel()
    }

    /**
     * Waits until [second] seconds have been ridden, ignoring time spent paused.
     * A second ridden in full before the clock stopped counts, so a pause at the
     * Planned Length can't hold the ride open.
     */
    private suspend fun awaitSecond(startedAt: Duration, second: Int) {
        while (true) {
            val ridden = (pausedAt ?: clock.now()) - startedAt - pausedTotal
            val target = second.seconds
            if (ridden >= target) return
            if (_paused.value) _paused.first { !it } else delay(target - ridden)
        }
    }

    private fun onEvent(event: TelemetryEvent) {
        when (event) {
            is BikeReading -> {
                bike = event
                bikeSignal.seenAt = event.at
            }
            is HrReading -> {
                hr = event
                hrSignal.seenAt = event.at
            }
            is ConnectionChange -> {
                val signal = signalOf(event.device)
                signal.connection = event.state
                if (event.state == ConnectionState.Connected) {
                    signal.seenAt = event.at
                } else when (event.device) {
                    TelemetryDevice.Bike -> bike = null
                    TelemetryDevice.HrStrap -> hr = null
                }
            }
        }
        updateLive()
    }

    private fun signalOf(device: TelemetryDevice): DeviceSignal = when (device) {
        TelemetryDevice.Bike -> bikeSignal
        TelemetryDevice.HrStrap -> hrSignal
    }

    /** Checks both devices and the bike's auto-pause on every tick of the ride clock. */
    private suspend fun monitorSignals(
        onAutoPause: suspend () -> Boolean,
        onAutoResume: suspend () -> Unit,
    ) {
        while (true) {
            checkSignals(onAutoPause, onAutoResume)
            delay(SIGNAL_CHECK_INTERVAL)
        }
    }

    private suspend fun checkSignals(
        onAutoPause: suspend () -> Boolean,
        onAutoResume: suspend () -> Unit,
    ) {
        val now = clock.now()
        val newlyLost = buildSet {
            if (bikeSignal.check(now)) add(TelemetryDevice.Bike)
            if (hrSignal.check(now)) add(TelemetryDevice.HrStrap)
        }
        val countdown = checkAutoPause(now, onAutoPause, onAutoResume)

        _signal.value = SignalState(
            bikeLost = bikeSignal.lost,
            hrStrapLost = hrSignal.lost,
            bikeAutoPauseInSeconds = countdown,
            autoPaused = autoPaused,
            bikeBack = bikeSignal.back,
            hrStrapBack = hrSignal.back,
        )
        updateLive()

        if (newlyLost.isNotEmpty()) runCatching { alerter.signalLost(newlyLost) }
    }

    /**
     * Counts a bike Signal Lost down to its auto-pause, and resumes the ride
     * when the bike returns. Returns the seconds left in the countdown, or null
     * when there is none.
     */
    private suspend fun checkAutoPause(
        now: Duration,
        onAutoPause: suspend () -> Boolean,
        onAutoResume: suspend () -> Unit,
    ): Int? {
        if (!bikeSignal.lost) {
            bikeLostSince = null
            bikeAutoPauseHandled = false
            if (autoPaused) {
                autoPaused = false
                onAutoResume()
                resumeClock()
            }
            return null
        }
        if (_paused.value) {
            // The rider paused during the countdown, so it is their pause now.
            if (!autoPaused) bikeLostSince = null
            return null
        }
        if (bikeAutoPauseHandled) return null

        val lostSince = bikeLostSince ?: now.also { bikeLostSince = it }
        val remaining = AUTO_PAUSE_AFTER - (now - lostSince)
        if (remaining > Duration.ZERO) return ceil(remaining.inWholeMilliseconds / 1000.0).toInt()

        // False when the rider paused at the same moment: then it is their pause.
        if (!onAutoPause()) return null
        bikeAutoPauseHandled = true
        autoPaused = true
        pause()
        return null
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
        val bikeLost = bikeSignal.isLost(now)
        val hrLost = hrSignal.isLost(now)
        _live.value = LiveNumbers(
            watts = if (bikeLost) null else bike?.watts,
            cadenceRpm = if (bikeLost) null else bike?.cadenceRpm,
            resistance = if (bikeLost) null else bike?.resistance,
            heartRateBpm = if (hrLost) null else hr?.bpm,
            bike = bikeSignal.connection,
            hrStrap = hrSignal.connection,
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

    /** One device's signal: its connection, when it last sent something fresh, and its "back" message. */
    private class DeviceSignal {
        var connection = ConnectionState.Disconnected

        /** When the device last sent something fresh; null until it first has. */
        var seenAt: Duration? = null

        /** Whether the device was Signal Lost at the last [check]. */
        var lost = false
            private set

        /** True briefly after the device comes back, so the bar can say so. */
        var back = false
            private set

        private var backUntil = Duration.ZERO

        /** A device that has never been seen is not lost: the rider may ride without it. */
        fun isLost(now: Duration): Boolean {
            val seenAt = seenAt ?: return false
            return connection != ConnectionState.Connected || now - seenAt > STALE_AFTER
        }

        /** Updates [lost] and [back] for [now]; true when the device has just gone Signal Lost. */
        fun check(now: Duration): Boolean {
            val wasLost = lost
            lost = isLost(now)
            when {
                lost -> back = false
                wasLost -> {
                    back = true
                    backUntil = now + BACK_VISIBLE_FOR
                }
                back && now >= backUntil -> back = false
            }
            return lost && !wasLost
        }
    }

    private companion object {
        val STALE_AFTER = 3.seconds
        val AUTO_PAUSE_AFTER = 10.seconds
        val BACK_VISIBLE_FOR = 3.seconds
        val SIGNAL_CHECK_INTERVAL = 100.milliseconds
    }
}
