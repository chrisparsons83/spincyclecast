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
import java.time.Clock

/**
 * A ride in progress: its Ride row is written when it starts, a Sample every
 * second while it runs, a Pause whenever the rider stops the ride clock, and
 * its summary when it ends.
 */
class RideInProgress private constructor(
    val rideId: Long,
    /** The live numbers, elapsed time and paused state, for the Ride Screen. */
    val recorder: RideRecorder,
    private val recording: Job,
    private val rides: RideDao,
    private val wallClock: Clock,
) {
    private var openPause: Pause? = null

    /** Stops the ride clock and stores the start of a pause. */
    suspend fun pause() {
        if (openPause != null) return
        recorder.pause()
        val pause = Pause(rideId = rideId, startedAt = wallClock.instant())
        openPause = pause.copy(id = rides.insert(pause))
    }

    /** Restarts the ride clock and closes the pause. */
    suspend fun resume() {
        val pause = openPause ?: return
        val resumedAt = wallClock.instant()
        rides.update(pause.copy(endedAt = resumedAt))
        openPause = null
        recorder.resume()
    }

    /** Stops recording, then works out the summary from the stored Samples and saves it on the ride. */
    suspend fun end(): RideSummary {
        openPause?.let {
            rides.update(it.copy(endedAt = wallClock.instant()))
            openPause = null
        }
        recording.cancelAndJoin()
        val samples = rides.samples(rideId)
        val summary = rideSummary(samples)
        val ride = checkNotNull(rides.ride(rideId)) { "ride $rideId is missing" }
        rides.update(
            ride.copy(status = RideStatus.Complete, actualLengthSeconds = summary.secondsRidden, summary = summary),
        )
        return summary
    }

    companion object {
        /** Starts recording a Free Ride from [source] in [scope]. */
        suspend fun startFreeRide(
            source: TelemetrySource,
            clock: MonotonicClock,
            wallClock: Clock,
            rides: RideDao,
            scope: CoroutineScope,
        ): RideInProgress {
            val rideId = rides.insert(
                Ride(startedAt = wallClock.instant(), timeZone = wallClock.zone.id, mode = RideMode.FreeRide),
            )
            val recorder = RideRecorder(source, clock)
            val recording = scope.launch { recorder.record(rideId) { rides.insert(it) } }
            return RideInProgress(rideId, recorder, recording, rides, wallClock)
        }
    }
}
