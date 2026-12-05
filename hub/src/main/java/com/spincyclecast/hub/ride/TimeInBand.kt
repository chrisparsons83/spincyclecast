package com.spincyclecast.hub.ride

import com.spincyclecast.hub.storage.Sample
import com.spincyclecast.hub.workout.WorkoutStep

/** Time in band is judged on watts averaged over this many seconds. */
internal const val IN_BAND_SMOOTHING_SECONDS = 3

/**
 * The seconds of [step] whose watts, averaged over that second and the two
 * before it, sat in the step's band. Smoothing keeps a single noisy reading
 * from counting against the rider; empty seconds are left out of the average,
 * and a second with no reading in its window is not in band. Partial Samples,
 * a step still being ridden, count the seconds recorded so far.
 */
internal fun secondsInBand(step: WorkoutStep, samples: List<Sample>): Int {
    val lastRecorded = samples.maxOfOrNull { it.secondOffset } ?: return 0
    val watts = samples.associate { it.secondOffset to it.watts }
    return (step.startSecond..minOf(step.endSecond - 1, lastRecorded)).count { second ->
        val window = (second - IN_BAND_SMOOTHING_SECONDS + 1..second).mapNotNull { watts[it] }
        window.isNotEmpty() && window.average() in step.watts
    }
}
