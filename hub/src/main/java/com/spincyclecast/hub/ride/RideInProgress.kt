package com.spincyclecast.hub.ride

import com.spincyclecast.hub.storage.Pause
import com.spincyclecast.hub.storage.Ride
import com.spincyclecast.hub.storage.RideDao
import com.spincyclecast.hub.storage.RideMode
import com.spincyclecast.hub.storage.RideStatus
import com.spincyclecast.hub.telemetry.MonotonicClock
import com.spincyclecast.hub.telemetry.TelemetrySource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock

/**
 * A ride in progress: its Ride row is written when it starts, a Sample every
 * second while it runs, a Pause whenever the ride clock stops (the rider's own
 * pause, or the bike's Signal Lost auto-pause), and its summary when it ends.
 */
class RideInProgress private constructor(
    val rideId: Long,
    /** The live numbers, elapsed time, paused state and signals, for the Ride Screen. */
    val recorder: RideRecorder,
    private val rides: RideDao,
    private val wallClock: Clock,
    scope: CoroutineScope,
) {
    private var openPause: Pause? = null

    /** Keeps the rider's pause and the bike auto-pause from both opening a Pause at once. */
    private val pausing = Mutex()

    private val recording: Job = scope.launch {
        recorder.record(
            rideId = rideId,
            onAutoPause = { pausing.withLock { storePause() } },
            onAutoResume = { pausing.withLock { closeOpenPause() } },
            write = { rides.insert(it) },
        )
    }

    /**
     * Stores the start of a pause, then stops the ride clock; the pause is
     * stored first so a failed write leaves the ride running, not paused with
     * no Pause to resume.
     */
    suspend fun pause() = pausing.withLock {
        if (storePause()) recorder.pause()
    }

    /** Closes the pause and restarts the ride clock. */
    suspend fun resume() = pausing.withLock {
        if (closeOpenPause()) recorder.resume()
    }

    /**
     * Closes any open pause and stops recording, then works out the summary
     * from the stored Samples and saves it on the ride.
     */
    suspend fun end(): RideSummary {
        pausing.withLock { closeOpenPause() }
        recording.cancelAndJoin()
        val samples = rides.samples(rideId)
        val summary = rideSummary(samples)
        val ride = checkNotNull(rides.ride(rideId)) { "ride $rideId is missing" }
        rides.update(
            ride.copy(status = RideStatus.Complete, actualLengthSeconds = summary.secondsRidden, summary = summary),
        )
        return summary
    }

    /** Stores a Pause row for the start of the clock stopping; false when a pause is already open. */
    private suspend fun storePause(): Boolean {
        if (openPause != null) return false
        val pause = Pause(rideId = rideId, startedAt = wallClock.instant())
        openPause = pause.copy(id = rides.insert(pause))
        return true
    }

    /** Stores the end of the open pause as now; false when the ride isn't paused. */
    private suspend fun closeOpenPause(): Boolean {
        val pause = openPause ?: return false
        rides.update(pause.copy(endedAt = wallClock.instant()))
        openPause = null
        return true
    }

    companion object {
        /** Starts recording a Free Ride from [source] in [scope]. */
        suspend fun startFreeRide(
            source: TelemetrySource,
            clock: MonotonicClock,
            wallClock: Clock,
            rides: RideDao,
            scope: CoroutineScope,
            alerter: RideAlerter = NoRideAlerter,
        ): RideInProgress {
            val rideId = rides.insert(
                Ride(startedAt = wallClock.instant(), timeZone = wallClock.zone.id, mode = RideMode.FreeRide),
            )
            val recorder = RideRecorder(source, clock, alerter)
            return RideInProgress(rideId, recorder, rides, wallClock, scope)
        }
    }
}
