package com.spincyclecast.hub.ride

import com.spincyclecast.hub.storage.Pause
import com.spincyclecast.hub.storage.Ride
import com.spincyclecast.hub.storage.RideMode
import com.spincyclecast.hub.storage.WorkoutFamily
import java.time.Duration
import java.time.Instant

/**
 * A ride the app died during, as the resume dialog shows it: what the ride was,
 * how long it had been ridden and when it stopped recording. Resuming turns the
 * missing time since [stoppedAt] into a Pause, so it is not mistaken for riding.
 */
data class ResumableRide(
    val rideId: Long,
    val mode: RideMode,
    val workoutFamily: WorkoutFamily?,
    val workoutShape: String?,
    /** The rider's time zone when the ride started, as an IANA id. */
    val timeZone: String,
    /** The last moment the ride recorded; the missing time since becomes a Pause. */
    val stoppedAt: Instant,
    val secondsRidden: Int,
)

/**
 * Describes [ride] so the rider can pick it back up. [samples] is how many
 * Samples it has and [pauses] its stored pauses; an open pause means the app
 * died while the ride was paused, so that is where it stopped. Otherwise the
 * ride stopped [samples] ridden seconds and its closed pauses after it started.
 */
fun resumableRide(ride: Ride, samples: Int, pauses: List<Pause>): ResumableRide {
    val openPause = pauses.firstOrNull { it.endedAt == null }
    // Summed whole, not per pause in seconds, so part seconds don't drop out.
    val paused = pauses.fold(Duration.ZERO) { total, pause ->
        pause.endedAt?.let { total + Duration.between(pause.startedAt, it) } ?: total
    }
    return ResumableRide(
        rideId = ride.id,
        mode = ride.mode,
        workoutFamily = ride.workoutFamily,
        workoutShape = ride.workoutShape,
        timeZone = ride.timeZone,
        stoppedAt = openPause?.startedAt ?: ride.startedAt.plusSeconds(samples.toLong()) + paused,
        secondsRidden = samples,
    )
}
