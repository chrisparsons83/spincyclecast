package com.spincyclecast.hub.workout

import com.spincyclecast.hub.storage.WorkoutFamily
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sign

/** A step's power target, in whole watts; the rider aims to hold between [low] and [high]. */
data class WattBand(val low: Int, val high: Int) {
    operator fun contains(watts: Double): Boolean = watts >= low && watts <= high
}

data class CadenceBand(val lowRpm: Int, val highRpm: Int)

/** What a step is for, which also names it on the Ride Screen. */
enum class StepKind { WarmUp, EnduranceBlock, Interval, Climb, Under, Over, Recovery, SteadyBlock, CoolDown }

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

    /** Whether the step asks for watts before cadence, as a warm-up or cool-down does. */
    val asksForWattsFirst: Boolean get() = kind == StepKind.WarmUp || kind == StepKind.CoolDown

    /** Whether, at [measuredWatts], the cadence is left to the rider: watts come first here and are in band. */
    fun leavesCadenceAlone(measuredWatts: Int?): Boolean =
        asksForWattsFirst && measuredWatts != null && measuredWatts.toDouble() in watts
}

/** Lengths a Workout can be planned for, in minutes. */
val WORKOUT_LENGTHS_MINUTES: IntProgression = 30..60 step 5

/** How far the rider can nudge Steady Watts for one ride, either way, in watts. */
const val MAX_NUDGE_WATTS = 20
const val NUDGE_STEP_WATTS = 5

/**
 * Generates a Workout's steps from Steady Watts: a pure function, so the same
 * plan always gives the same steps. Every target scales from the nudged Steady
 * Watts; the nudge is this ride's only. Endurance has no [shape]; every other
 * family needs one of its own, and it must fit the length (see [fitsIn]).
 *
 * Each step's watt band is a range of percentages of the nudged Steady Watts.
 * Every Workout opens with 2 minutes at 60–70% and closes with 2 minutes at
 * 60–70%, both spun at 60–70 rpm. Every family but Endurance follows the first
 * with 3 more minutes of warm-up at 95–105%, before the reps.
 *
 * Endurance holds one block at 95–105% between them, so minutes 10–25 always
 * fall inside the block at every length from 30 to 60 minutes.
 *
 * A shape's main set is its reps, each followed by a recovery at 80–95%, scaled
 * from the 45-minute ride it is written for: total work time scales with the
 * main set's time, the rep count rounds to the nearest whole number (at least
 * 2), then each rep stretches or shrinks by up to 25% in 15-second steps
 * (whole minutes for Variance) towards that work time, never past the main
 * set. Watts never change with length. Whole minutes left over become a
 * steady block at 95–105% before the cool-down; the seconds left over lengthen
 * the last recovery.
 *
 * A step's cadence is its family's. Where the Cadence Band follows the rider's
 * knob instead (see the Cue engine), it goes unused.
 */
fun generateWorkout(
    family: WorkoutFamily,
    shape: WorkoutShape?,
    lengthMinutes: Int,
    steadyWatts: Int,
    nudgeWatts: Int,
): List<WorkoutStep> {
    require(lengthMinutes in WORKOUT_LENGTHS_MINUTES) { "a Workout is 30–60 minutes in 5-minute steps, not $lengthMinutes" }
    if (family == WorkoutFamily.Endurance) {
        require(shape == null) { "Endurance has no Workout Shapes, not $shape" }
    } else {
        require(shape?.family == family) { "a $family Workout needs one of its own shapes, not $shape" }
    }
    val steps = StepsBuilder(steadyWatts + nudgeWatts)
    steps.lightSpin(StepKind.WarmUp)
    if (shape == null) {
        steps.add(lengthMinutes * 60 - 2 * LIGHT_SPIN_SECONDS, StepKind.EnduranceBlock, STEADY_PERCENT)
    } else {
        steps.add(WARM_UP_AT_STEADY_SECONDS, StepKind.WarmUp, STEADY_PERCENT)
        val mainSeconds = mainSetSeconds(lengthMinutes)
        val reps = requireNotNull(scaledReps(shape, mainSeconds)) { "$shape doesn't fit a $lengthMinutes-minute ride" }
        steps.mainSet(shape, reps, mainSeconds)
    }
    steps.lightSpin(StepKind.CoolDown)
    return steps.steps
}

/**
 * Whether this shape fits a ride of [lengthMinutes]: its reps, at their
 * shortest, and their recoveries must fit the main set. Long Climbs don't fit
 * rides of 35 minutes or less, nor Long Swings rides of 30.
 */
fun WorkoutShape.fitsIn(lengthMinutes: Int): Boolean = scaledReps(this, mainSetSeconds(lengthMinutes)) != null

/** The shortest Workout length this shape fits. */
val WorkoutShape.shortestLengthMinutes: Int get() = WORKOUT_LENGTHS_MINUTES.first { fitsIn(it) }

/** The main set of a shape's ride: its length less the two warm-up steps and the cool-down. */
private fun mainSetSeconds(lengthMinutes: Int) = lengthMinutes * 60 - 2 * LIGHT_SPIN_SECONDS - WARM_UP_AT_STEADY_SECONDS

/** How many reps a main set of [mainSeconds] has, and how long each is. */
private data class Reps(val count: Int, val seconds: Int)

/** [shape]'s reps scaled to a main set of [mainSeconds]; null when they can't fit. */
private fun scaledReps(shape: WorkoutShape, mainSeconds: Int): Reps? {
    val scale = mainSeconds.toDouble() / MAIN_SET_SECONDS_AT_45
    val count = maxOf(MIN_REPS, (shape.reps * scale).roundToInt())
    val repStepSeconds = if (shape.family == WorkoutFamily.Variance) 60 else 15
    val shortest = ceil(shape.repSeconds * (1 - MAX_REP_CHANGE) / repStepSeconds).toInt() * repStepSeconds
    val longest = floor(shape.repSeconds * (1 + MAX_REP_CHANGE) / repStepSeconds).toInt() * repStepSeconds
    val wanted = (shape.reps * shape.repSeconds * scale / count / repStepSeconds).roundToInt() * repStepSeconds
    val fitting = Math.floorDiv(mainSeconds / count - shape.recoverySeconds, repStepSeconds) * repStepSeconds
    val seconds = minOf(wanted, longest, fitting)
    return if (seconds < shortest) null else Reps(count, seconds)
}

private class StepsBuilder(private val watts: Int) {
    val steps = mutableListOf<WorkoutStep>()
    val endSecond: Int get() = steps.lastOrNull()?.endSecond ?: 0

    fun add(seconds: Int, kind: StepKind, percent: IntRange, cadence: CadenceBand = EASY_CADENCE) {
        steps += WorkoutStep(endSecond, endSecond + seconds, kind, band(watts, percent), cadence)
    }

    /** The easy spin that opens the warm-up and makes up the cool-down. */
    fun lightSpin(kind: StepKind) = add(LIGHT_SPIN_SECONDS, kind, LIGHT_SPIN_PERCENT, LIGHT_SPIN_CADENCE)

    fun mainSet(shape: WorkoutShape, reps: Reps, mainSeconds: Int) {
        val leftover = mainSeconds - reps.count * (reps.seconds + shape.recoverySeconds)
        repeat(reps.count) { rep ->
            addRep(shape, reps.seconds)
            val lastRep = rep == reps.count - 1
            add(shape.recoverySeconds + if (lastRep) leftover % 60 else 0, StepKind.Recovery, RECOVERY_PERCENT)
        }
        if (leftover >= 60) add(leftover / 60 * 60, StepKind.SteadyBlock, STEADY_PERCENT)
    }

    private fun addRep(shape: WorkoutShape, seconds: Int) {
        when (shape.family) {
            WorkoutFamily.Intervals -> add(seconds, StepKind.Interval, intervalPercent(shape), INTERVALS_CADENCE)
            // Three equal rising stairs; a rep is a whole number of 15-second steps, so they share it exactly.
            WorkoutFamily.Hills -> CLIMB_PERCENTS.forEach { add(seconds / CLIMB_PERCENTS.size, StepKind.Climb, it, HILLS_CADENCE) }
            WorkoutFamily.Variance -> swings(shape, seconds).forEach { (under, overMinutes) ->
                add(under * 60, StepKind.Under, UNDER_PERCENT)
                add(overMinutes * 60, StepKind.Over, OVER_PERCENT)
            }
            WorkoutFamily.Endurance -> error("Endurance has no reps")
        }
    }
}

/**
 * A Variance rep of [seconds] as its swings, each as minutes under then over.
 * The 45-minute rep's swings repeat its pattern; a rep stretched or shrunk
 * gains or loses whole minutes under, one swing at a time from the first, so
 * every swing still ends over.
 */
private fun swings(shape: WorkoutShape, seconds: Int): List<Pair<Int, Int>> {
    val (under, over) = when (shape) {
        WorkoutShape.QuickSwings, WorkoutShape.LongSwings -> 2 to 1
        WorkoutShape.Surges -> 4 to 1
        WorkoutShape.ShortIntervals, WorkoutShape.ClassicIntervals, WorkoutShape.LongIntervals,
        WorkoutShape.ShortClimbs, WorkoutShape.SteadyClimbs, WorkoutShape.LongClimbs,
        -> error("$shape is not a Variance shape")
    }
    val count = shape.repSeconds / 60 / (under + over)
    val unders = MutableList(count) { under }
    var change = seconds / 60 - shape.repSeconds / 60
    var swing = 0
    while (change != 0) {
        val step = change.sign
        unders[swing % count] += step
        change -= step
        swing++
    }
    return unders.map { it to over }
}

private fun intervalPercent(shape: WorkoutShape) = when (shape) {
    WorkoutShape.ShortIntervals -> 130..155
    WorkoutShape.ClassicIntervals -> 125..150
    WorkoutShape.LongIntervals -> 120..145
    WorkoutShape.ShortClimbs, WorkoutShape.SteadyClimbs, WorkoutShape.LongClimbs,
    WorkoutShape.QuickSwings, WorkoutShape.LongSwings, WorkoutShape.Surges,
    -> error("$shape is not an Intervals shape")
}

/** [percent] of [watts], rounded to whole watts. */
private fun band(watts: Int, percent: IntRange) = WattBand(
    low = (watts * percent.first / 100.0).roundToInt(),
    high = (watts * percent.last / 100.0).roundToInt(),
)

private const val LIGHT_SPIN_SECONDS = 2 * 60
private val LIGHT_SPIN_PERCENT = 60..70
private const val WARM_UP_AT_STEADY_SECONDS = 3 * 60
private val STEADY_PERCENT = 95..105
private val RECOVERY_PERCENT = 80..95
private val UNDER_PERCENT = 105..115
private val OVER_PERCENT = 125..145
private const val MIN_REPS = 2
private const val MAX_REP_CHANGE = 0.25

/** The main set of the 45-minute ride every shape is written for. */
private val MAIN_SET_SECONDS_AT_45 = mainSetSeconds(45)
private val LIGHT_SPIN_CADENCE = CadenceBand(60, 70)
private val EASY_CADENCE = CadenceBand(80, 95)
private val INTERVALS_CADENCE = CadenceBand(90, 105)
private val HILLS_CADENCE = CadenceBand(60, 75)
private val CLIMB_PERCENTS = listOf(115..125, 120..130, 125..135)
