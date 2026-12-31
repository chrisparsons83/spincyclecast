package com.spincyclecast.hub.ride

import com.spincyclecast.hub.storage.Sample
import kotlin.math.roundToInt

/** What a ride in progress has done so far, for the Telemetry Overlay. */
data class RideSoFar(
    /** Watts averaged over the last 3 Samples that have any; null when none do. */
    val watts: Int? = null,
    /**
     * [watts] as it stood at each of the last [TRACE_SECONDS] seconds ridden,
     * oldest first; null for a second whose Sample has no watts.
     */
    val recentWatts: List<Int?> = emptyList(),
    /** The heart rate at each of those seconds; null for a Sample without one. */
    val recentHeartRates: List<Int?> = emptyList(),
    /** The kcal so far, worked out as the summary will. */
    val kcal: Int = 0,
)

/** [samples]' ride so far: the summary's kcal, the last 3 seconds' watts, and the last [TRACE_SECONDS] seconds. */
internal fun rideSoFar(samples: List<Sample>): RideSoFar {
    val first = (samples.size - TRACE_SECONDS).coerceAtLeast(0)
    return RideSoFar(
        watts = recentWatts(samples),
        recentWatts = (first until samples.size).map { second ->
            samples[second].watts?.let { recentWatts(samples.subList(0, second + 1)) }
        },
        recentHeartRates = samples.subList(first, samples.size).map { it.heartRateBpm },
        kcal = rideSummary(samples).kilocalories.roundToInt(),
    )
}

/** Watts averaged over the last 3 of [samples] that have any; null when none do. */
internal fun recentWatts(samples: List<Sample>): Int? {
    val recent = samples.takeLast(IN_BAND_SMOOTHING_SECONDS).mapNotNull { it.watts }
    return recent.takeIf { it.isNotEmpty() }?.average()?.roundToInt()
}

/** How much of the ride just ridden the Telemetry Overlay's charts show. */
private const val TRACE_SECONDS = 30
