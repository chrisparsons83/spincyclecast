package com.spincyclecast.hub.ride

import com.spincyclecast.hub.storage.RideDao
import com.spincyclecast.hub.storage.RideStatus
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
        val summary = rideSummary(rides.samples(ride.id), rides.workoutSteps(ride.id))
        rides.update(ride.copy(actualLengthSeconds = summary.secondsRidden, summary = summary))
    }
    return finished.size
}
