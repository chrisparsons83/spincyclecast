package com.spincyclecast.hub.ride

import com.spincyclecast.hub.workout.StepKind
import com.spincyclecast.hub.workout.WattBand

/** The Ride Screen's one-line step readout: the step, its watt band and the time left in it. */
data class StepReadout(val kind: StepKind, val watts: WattBand, val secondsLeft: Int)
