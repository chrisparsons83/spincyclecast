package com.spincyclecast.hub.ride

import com.spincyclecast.hub.settings.HrBand
import com.spincyclecast.hub.storage.Sample
import com.spincyclecast.hub.workout.WorkoutStep

/**
 * How a ride went, worked out from its Samples and frozen steps alone, so it
 * can always be recomputed. [estimatedSeconds] counts the missing seconds that
 * were filled in by interpolation for the work, average watts and Watts at
 * Target HR; longer gaps are left out.
 */
data class RideSummary(
    val secondsRidden: Int,
    val kilojoules: Double,
    val kilocalories: Double,
    val averageWatts: Double?,
    val peakWatts: Int?,
    val averageHeartRateBpm: Double?,
    val maxHeartRateBpm: Int?,
    val averageCadenceRpm: Double?,
    val estimatedSeconds: Int = 0,
    /** For each of a Workout's steps in order, the seconds its 3-s smoothed watts were in band; empty for a Free Ride. */
    val stepSecondsInBand: List<Int> = emptyList(),
    /**
     * The mean watts over minutes 10–25 while HR sat in the Endurance HR band;
     * null for a ride that isn't Endurance, had no HR, or never got there.
     */
    val wattsAtTargetHr: Double? = null,
)

/**
 * Summarises a ride from its Samples, one per second ridden. Empty fields are
 * left out of averages and peaks and add no work, except watts: a gap of up to
 * [MAX_ESTIMATED_GAP_SECONDS] with a reading on either side is interpolated,
 * because a brief Signal Lost blip should not skew the work or average.
 *
 * Each of a Workout's [steps] counts the seconds it held its watt band. An
 * Endurance ride passes its [targetHrBand], the Endurance HR band in force, to
 * measure its Watts at Target HR.
 */
fun rideSummary(
    samples: List<Sample>,
    steps: List<WorkoutStep> = emptyList(),
    targetHrBand: HrBand? = null,
): RideSummary {
    val watts = samples.map { it.watts }
    val heartRates = samples.mapNotNull { it.heartRateBpm }
    val estimatedWatts = estimateShortGaps(watts)
    val estimatedHeartRates = targetHrBand?.let { estimateShortGaps(samples.map { it.heartRateBpm }) }
    val wattsAtTargetHr = targetHrBand?.let { band -> wattsAtTargetHr(estimatedWatts, estimatedHeartRates, band) }
    val work = estimatedWatts.filterNotNull()
    // Each second's watts are its joules.
    val kilojoules = work.sumOf { it.value } / 1000.0
    return RideSummary(
        secondsRidden = samples.size,
        kilojoules = kilojoules,
        kilocalories = kilojoules / (GROSS_EFFICIENCY * JOULES_PER_CALORIE),
        averageWatts = work.takeIf { it.isNotEmpty() }?.map { it.value }?.average(),
        peakWatts = watts.filterNotNull().maxOrNull(),
        averageHeartRateBpm = heartRates.averageOrNull(),
        maxHeartRateBpm = heartRates.maxOrNull(),
        averageCadenceRpm = samples.mapNotNull { it.cadenceRpm }.averageOrNull(),
        estimatedSeconds = estimatedSeconds(estimatedWatts, estimatedHeartRates, wattsAtTargetHr != null),
        stepSecondsInBand = steps.map { step -> secondsInBand(step, samples) },
        wattsAtTargetHr = wattsAtTargetHr,
    )
}

/**
 * The seconds the summary filled in by interpolation: every estimated watt,
 * plus every estimated heart rate inside the Watts at Target HR window when
 * that figure exists, since both change a number the rider reads.
 */
private fun estimatedSeconds(
    estimatedWatts: List<Estimate?>,
    estimatedHeartRates: List<Estimate?>?,
    hasWattsAtTargetHr: Boolean,
): Int = estimatedWatts.indices.count { second ->
    val estimatedWatt = estimatedWatts[second]?.estimated == true
    val estimatedHeartRate = hasWattsAtTargetHr &&
        second in TARGET_HR_WINDOW_SECONDS &&
        estimatedHeartRates?.get(second)?.estimated == true
    estimatedWatt || estimatedHeartRate
}

/**
 * The mean watts over minutes 10–25 of the ride while HR sat in [band], or
 * null when no second in that window was in band. [estimatedHeartRates] are
 * the ride's HR with short gaps filled in, so a strap blip doesn't drop
 * in-band seconds.
 */
private fun wattsAtTargetHr(
    estimatedWatts: List<Estimate?>,
    estimatedHeartRates: List<Estimate?>?,
    band: HrBand,
): Double? {
    val heartRates = estimatedHeartRates ?: return null
    return TARGET_HR_WINDOW_SECONDS
        .filter { second ->
            val heartRate = heartRates.getOrNull(second)?.value ?: return@filter false
            heartRate >= band.lowBpm && heartRate <= band.highBpm
        }
        .mapNotNull { second -> estimatedWatts.getOrNull(second)?.value }
        .takeIf { it.isNotEmpty() }
        ?.average()
}

/** One second's value: as stored, or interpolated across a short gap. */
private data class Estimate(val value: Double, val estimated: Boolean)

/**
 * Each second's value, with every gap of up to [MAX_ESTIMATED_GAP_SECONDS]
 * between two readings interpolated; null for a second in a longer gap or
 * at either end of the ride.
 */
private fun estimateShortGaps(values: List<Int?>): List<Estimate?> {
    val estimates = MutableList<Estimate?>(values.size) { null }
    var previous: Int? = null
    var index = 0
    while (index < values.size) {
        val value = values[index]
        if (value != null) {
            estimates[index] = Estimate(value.toDouble(), estimated = false)
            previous = value
            index++
            continue
        }
        var end = index
        while (end < values.size && values[end] == null) end++
        val next = values.getOrNull(end)
        val gap = end - index
        if (previous != null && next != null && gap <= MAX_ESTIMATED_GAP_SECONDS) {
            for (offset in 1..gap) {
                val interpolated = previous + (next - previous) * offset.toDouble() / (gap + 1)
                estimates[index + offset - 1] = Estimate(interpolated, estimated = true)
            }
        }
        index = end
    }
    return estimates
}

/** Minutes 10–25 of the ride, by second offset: where Watts at Target HR is measured. */
private val TARGET_HR_WINDOW_SECONDS = 10 * 60 until 25 * 60

/** A missing stretch longer than this is left out of kcal and average watts rather than guessed. */
private const val MAX_ESTIMATED_GAP_SECONDS = 30

/** The share of food energy a rider turns into work at the pedals; one constant, so kcal ≈ kJ. */
private const val GROSS_EFFICIENCY = 0.24
private const val JOULES_PER_CALORIE = 4.184

private fun List<Number>.averageOrNull(): Double? = takeIf { it.isNotEmpty() }?.map { it.toDouble() }?.average()
