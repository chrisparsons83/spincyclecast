package com.spincyclecast.hub.ride

import com.spincyclecast.hub.storage.Sample
import com.spincyclecast.hub.workout.WorkoutStep

/**
 * How a ride went, worked out from its Samples and frozen steps alone, so it
 * can always be recomputed. [estimatedSeconds] counts the missing seconds that
 * were filled in by interpolation for the work and average watts; longer gaps
 * are left out.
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
)

/**
 * Summarises a ride from its Samples, one per second ridden. Empty fields are
 * left out of averages and peaks and add no work, except watts: a gap of up to
 * [MAX_ESTIMATED_GAP_SECONDS] with a reading on either side is interpolated,
 * because a brief Signal Lost blip should not skew the work or average.
 *
 * Each of a Workout's [steps] counts the seconds it held its watt band.
 */
fun rideSummary(samples: List<Sample>, steps: List<WorkoutStep> = emptyList()): RideSummary {
    val watts = samples.map { it.watts }
    val heartRates = samples.mapNotNull { it.heartRateBpm }
    val work = workSeconds(watts)
    // Each second's watts are its joules.
    val kilojoules = work.sumOf { it.watts } / 1000.0
    return RideSummary(
        secondsRidden = samples.size,
        kilojoules = kilojoules,
        kilocalories = kilojoules / (GROSS_EFFICIENCY * JOULES_PER_CALORIE),
        averageWatts = work.takeIf { it.isNotEmpty() }?.map { it.watts }?.average(),
        peakWatts = watts.filterNotNull().maxOrNull(),
        averageHeartRateBpm = heartRates.averageOrNull(),
        maxHeartRateBpm = heartRates.maxOrNull(),
        averageCadenceRpm = samples.mapNotNull { it.cadenceRpm }.averageOrNull(),
        estimatedSeconds = work.count { it.estimated },
        stepSecondsInBand = steps.map { step -> secondsInBand(step, samples) },
    )
}

/**
 * The seconds of [step] whose watts, averaged over that second and the two
 * before it, sat in the step's band. Smoothing keeps a single noisy reading
 * from counting against the rider; empty seconds are left out of the average,
 * and a second with no reading in its window is not in band.
 */
private fun secondsInBand(step: WorkoutStep, samples: List<Sample>): Int {
    val watts = samples.associate { it.secondOffset to it.watts }
    return (step.startSecond until step.endSecond).count { second ->
        val window = (second - SMOOTHING_SECONDS + 1..second).mapNotNull { watts[it] }
        window.isNotEmpty() && window.average() in step.watts
    }
}

/** One second of the ride's work: a stored watt value, or one interpolated across a short gap. */
private data class WorkSecond(val watts: Double, val estimated: Boolean)

private fun workSeconds(watts: List<Int?>): List<WorkSecond> {
    val work = mutableListOf<WorkSecond>()
    var previous: Int? = null
    var index = 0
    while (index < watts.size) {
        val value = watts[index]
        if (value != null) {
            work += WorkSecond(value.toDouble(), estimated = false)
            previous = value
            index++
            continue
        }
        var end = index
        while (end < watts.size && watts[end] == null) end++
        val next = watts.getOrNull(end)
        val gap = end - index
        if (previous != null && next != null && gap <= MAX_ESTIMATED_GAP_SECONDS) {
            for (offset in 1..gap) {
                val interpolated = previous + (next - previous) * offset.toDouble() / (gap + 1)
                work += WorkSecond(interpolated, estimated = true)
            }
        }
        index = end
    }
    return work
}

/** Time in band is judged on watts averaged over this many seconds. */
private const val SMOOTHING_SECONDS = 3

/** A missing stretch longer than this is left out of kcal and average watts rather than guessed. */
private const val MAX_ESTIMATED_GAP_SECONDS = 30

/** The share of food energy a rider turns into work at the pedals; one constant, so kcal ≈ kJ. */
private const val GROSS_EFFICIENCY = 0.24
private const val JOULES_PER_CALORIE = 4.184

private fun List<Number>.averageOrNull(): Double? = takeIf { it.isNotEmpty() }?.map { it.toDouble() }?.average()
