package com.spincyclecast.hub.ride

import com.spincyclecast.hub.storage.Sample

/** How a ride went, worked out from its Samples alone, so it can always be recomputed. */
data class RideSummary(
    val secondsRidden: Int,
    val kilojoules: Double,
    val kilocalories: Double,
    val averageWatts: Double?,
    val peakWatts: Int?,
    val averageHeartRateBpm: Double?,
    val maxHeartRateBpm: Int?,
    val averageCadenceRpm: Double?,
)

/**
 * Summarises a ride from its Samples, one per second ridden. Empty fields are
 * left out of averages and peaks and add no work.
 */
fun rideSummary(samples: List<Sample>): RideSummary {
    val watts = samples.mapNotNull { it.watts }
    val heartRates = samples.mapNotNull { it.heartRateBpm }
    // Each Sample is one second, so its watts are joules.
    val kilojoules = watts.sum() / 1000.0
    return RideSummary(
        secondsRidden = samples.size,
        kilojoules = kilojoules,
        kilocalories = kilojoules / (GROSS_EFFICIENCY * JOULES_PER_CALORIE),
        averageWatts = watts.averageOrNull(),
        peakWatts = watts.maxOrNull(),
        averageHeartRateBpm = heartRates.averageOrNull(),
        maxHeartRateBpm = heartRates.maxOrNull(),
        averageCadenceRpm = samples.mapNotNull { it.cadenceRpm }.averageOrNull(),
    )
}

/** The share of food energy a rider turns into work at the pedals; one constant, so kcal ≈ kJ. */
private const val GROSS_EFFICIENCY = 0.24
private const val JOULES_PER_CALORIE = 4.184

private fun List<Number>.averageOrNull(): Double? = takeIf { it.isNotEmpty() }?.map { it.toDouble() }?.average()
