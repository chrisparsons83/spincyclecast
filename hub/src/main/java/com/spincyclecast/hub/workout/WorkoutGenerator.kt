package com.spincyclecast.hub.workout

import com.spincyclecast.hub.storage.WorkoutFamily
import kotlin.math.roundToInt

/** A step's power target, in whole watts; the rider aims to hold between [low] and [high]. */
data class WattBand(val low: Int, val high: Int) {
    operator fun contains(watts: Double): Boolean = watts >= low && watts <= high
}

data class CadenceBand(val lowRpm: Int, val highRpm: Int)

/** What a step is for, which also names it on the Ride Screen. */
enum class StepKind { WarmUp, EnduranceBlock, CoolDown }

/**
 * One timed step of a Workout, frozen when the ride starts so later tuning of
 * the generator never rewrites a past ride. Times are seconds of riding: the
 * ride clock, which stops while paused.
 */
data class WorkoutStep(
    val startSecond: Int,
    /** Exclusive. */
    val endSecond: Int,
    val kind: StepKind,
    val watts: WattBand,
    val cadence: CadenceBand,
) {
    val lengthSeconds: Int get() = endSecond - startSecond
}

/** Lengths a Workout can be planned for, in minutes. */
val WORKOUT_LENGTHS_MINUTES: IntProgression = 30..60 step 5

/** How far the rider can nudge Steady Watts for one ride, either way, in watts. */
const val MAX_NUDGE_WATTS = 20
const val NUDGE_STEP_WATTS = 5

/**
 * Generates a Workout's steps from Steady Watts: a pure function, so the same
 * plan always gives the same steps. Every target scales from the nudged Steady
 * Watts; the nudge is this ride's only.
 *
 * Each step's watt band is its percentage of the nudged Steady Watts ± 5
 * points (the Endurance block is 95–105%). Endurance is a warm-up of 8 minutes
 * at 60/70/85% (3/3/2 min; 2/2/2 for rides of 35 minutes or less), one steady
 * block, and a 5-minute cool-down at 60%, so minutes 10–25 always fall inside
 * the block at every length from 30 to 60 minutes.
 */
fun generateWorkout(family: WorkoutFamily, lengthMinutes: Int, steadyWatts: Int, nudgeWatts: Int): List<WorkoutStep> {
    require(family == WorkoutFamily.Endurance) { "$family Workouts are not generated yet" }
    require(lengthMinutes in WORKOUT_LENGTHS_MINUTES) { "a Workout is 30–60 minutes in 5-minute steps, not $lengthMinutes" }
    val watts = steadyWatts + nudgeWatts
    val cadence = ENDURANCE_CADENCE
    val warmUpMinutes = if (lengthMinutes <= SHORT_RIDE_MINUTES) listOf(2, 2, 2) else listOf(3, 3, 2)

    val steps = mutableListOf<WorkoutStep>()
    fun add(minutes: Int, kind: StepKind, percent: Int) {
        val start = steps.lastOrNull()?.endSecond ?: 0
        steps += WorkoutStep(start, start + minutes * 60, kind, band(watts, percent), cadence)
    }
    warmUpMinutes.zip(WARM_UP_PERCENTS).forEach { (minutes, percent) -> add(minutes, StepKind.WarmUp, percent) }
    add(lengthMinutes - warmUpMinutes.sum() - COOL_DOWN_MINUTES, StepKind.EnduranceBlock, 100)
    add(COOL_DOWN_MINUTES, StepKind.CoolDown, COOL_DOWN_PERCENT)
    return steps
}

/** [percent] of [watts] ± 5 points, rounded to whole watts. */
private fun band(watts: Int, percent: Int) = WattBand(
    low = (watts * (percent - BAND_HALF_WIDTH_PERCENT) / 100.0).roundToInt(),
    high = (watts * (percent + BAND_HALF_WIDTH_PERCENT) / 100.0).roundToInt(),
)

private const val SHORT_RIDE_MINUTES = 35
private const val COOL_DOWN_MINUTES = 5
private const val COOL_DOWN_PERCENT = 60
private const val BAND_HALF_WIDTH_PERCENT = 5
private val WARM_UP_PERCENTS = listOf(60, 70, 85)
private val ENDURANCE_CADENCE = CadenceBand(80, 95)
