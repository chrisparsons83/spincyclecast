package com.spincyclecast.hub.ride

import com.spincyclecast.hub.storage.Pause
import com.spincyclecast.hub.storage.Ride
import com.spincyclecast.hub.storage.RideMode
import com.spincyclecast.hub.storage.WorkoutFamily
import com.spincyclecast.hub.workout.WorkoutShape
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
    val workoutShape: WorkoutShape?,
    /** The rider's time zone when the ride started, as an IANA id. */
    val timeZone: String,
    /** The last moment the ride recorded; the missing time since becomes a Pause. */
    val stoppedAt: Instant,
    val secondsRidden: Int,
)

/**
 * Describes [ride] so the rider can pick it back up, from how many Samples it
 * has ([sampleCount]) and its stored [pauses].
 */
fun resumableRide(ride: Ride, sampleCount: Int, pauses: List<Pause>): ResumableRide = ResumableRide(
    rideId = ride.id,
    mode = ride.mode,
    workoutFamily = ride.workoutFamily,
    workoutShape = ride.workoutShape,
    timeZone = ride.timeZone,
    stoppedAt = stoppedAt(ride, sampleCount, pauses),
    secondsRidden = sampleCount,
)

/**
 * The last moment an interrupted ride recorded. An open pause means the app
 * died while the ride was paused, so that is where it stopped; otherwise it
 * stopped [sampleCount] ridden seconds and its closed pauses after it started.
 */
fun stoppedAt(ride: Ride, sampleCount: Int, pauses: List<Pause>): Instant {
    pauses.openPause()?.let { return it.startedAt }
    // Summed whole, not per pause in seconds, so part seconds don't drop out.
    val paused = pauses.fold(Duration.ZERO) { total, pause ->
        pause.endedAt?.let { total + Duration.between(pause.startedAt, it) } ?: total
    }
    return ride.startedAt.plusSeconds(sampleCount.toLong()) + paused
}

/** The pause still open among a ride's stored pauses, if the ride is paused. */
fun List<Pause>.openPause(): Pause? = firstOrNull { it.endedAt == null }
