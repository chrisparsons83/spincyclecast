package com.spincyclecast.hub.ride

import com.spincyclecast.hub.storage.Sample
import kotlin.math.roundToInt

/** What a ride in progress has done so far, for the Telemetry Overlay. */
data class RideSoFar(
    /** Watts averaged over the last 3 Samples that have any; null when none do. */
    val recentWatts: Int? = null,
    /** The average watts so far, worked out as the summary will. */
    val averageWatts: Int? = null,
    /** The kcal so far, worked out as the summary will. */
    val kcal: Int = 0,
)

/** [samples]' ride so far: the summary's average and kcal, and the last 3 seconds' watts. */
internal fun rideSoFar(samples: List<Sample>): RideSoFar {
    val summary = rideSummary(samples)
    val recent = samples.takeLast(IN_BAND_SMOOTHING_SECONDS).mapNotNull { it.watts }
    return RideSoFar(
        recentWatts = recent.takeIf { it.isNotEmpty() }?.average()?.roundToInt(),
        averageWatts = summary.averageWatts?.roundToInt(),
        kcal = summary.kilocalories.roundToInt(),
    )
}
