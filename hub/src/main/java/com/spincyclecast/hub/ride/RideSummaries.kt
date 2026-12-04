package com.spincyclecast.hub.ride

import com.spincyclecast.hub.storage.RideDao

/**
 * Rebuilds every ride's summary from its Samples, as the debug "recompute all"
 * action asks (the summary is always a pure function of the Samples). Returns
 * how many rides were rebuilt.
 */
suspend fun recomputeSummaries(rides: RideDao): Int {
    val all = rides.allRides()
    for (ride in all) {
        val summary = rideSummary(rides.samples(ride.id))
        rides.update(ride.copy(actualLengthSeconds = summary.secondsRidden, summary = summary))
    }
    return all.size
}
