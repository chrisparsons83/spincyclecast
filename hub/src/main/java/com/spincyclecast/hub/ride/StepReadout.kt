package com.spincyclecast.hub.ride

import com.spincyclecast.hub.workout.StepKind
import com.spincyclecast.hub.workout.WattBand
import com.spincyclecast.hub.workout.WorkoutStep

/** The Ride Screen's one-line step readout: the step, its watt band and the time left in it. */
data class StepReadout(val kind: StepKind, val watts: WattBand, val secondsLeft: Int)

/**
 * The readout after [secondsRidden] seconds of riding: the step that second
 * falls in. Null for a Free Ride, or once the Workout's steps are all done.
 */
fun stepReadout(steps: List<WorkoutStep>, secondsRidden: Int): StepReadout? {
    val step = steps.firstOrNull { secondsRidden >= it.startSecond && secondsRidden < it.endSecond } ?: return null
    return StepReadout(step.kind, step.watts, step.endSecond - secondsRidden)
}
