package com.spincyclecast.hub.ride

import com.spincyclecast.hub.storage.WorkoutFamily

/** The ride the wizard chose, before it starts. */
sealed interface RidePlan {
    /** No targets and no planned length. */
    data object FreeRide : RidePlan

    /** A generated Workout; [nudgeWatts] adjusts Steady Watts for this ride only. */
    data class Workout(val family: WorkoutFamily, val lengthMinutes: Int, val nudgeWatts: Int) : RidePlan
}
