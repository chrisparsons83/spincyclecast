package com.spincyclecast.hub.ride

import com.spincyclecast.hub.settings.HrBand
import com.spincyclecast.hub.storage.Ride
import com.spincyclecast.hub.storage.RideDao
import com.spincyclecast.hub.storage.RideStatus
import com.spincyclecast.hub.storage.WorkoutFamily
import com.spincyclecast.hub.storage.workoutSteps

/**
 * Rebuilds every finished ride's summary from its Samples and steps, as the
 * debug "recompute all" action asks (the summary is always a pure function of
 * them). An interrupted ride keeps no summary until it is resumed or ended.
 * Rebuilding is idempotent, so a run cut short is mended by running it again.
 * Returns how many rides were rebuilt.
 */
suspend fun recomputeSummaries(rides: RideDao): Int {
    val finished = rides.ridesWithStatus(RideStatus.Complete)
    for (ride in finished) {
        val summary = summarise(ride, rides)
        rides.update(ride.copy(actualLengthSeconds = summary.secondsRidden, summary = summary))
    }
    return finished.size
}

/** Works out [ride]'s summary from its stored Samples and steps, and the HR band it was ridden to. */
internal suspend fun summarise(ride: Ride, rides: RideDao): RideSummary =
    rideSummary(rides.samples(ride.id), rides.workoutSteps(ride.id), ride.targetHrBand())

/** The Endurance HR band an Endurance ride was ridden to, for its Watts at Target HR and its HR chart; null for any other ride. */
internal fun Ride.targetHrBand(): HrBand? {
    if (workoutFamily != WorkoutFamily.Endurance) return null
    return HrBand(hrBandLowBpm ?: return null, hrBandHighBpm ?: return null)
}
