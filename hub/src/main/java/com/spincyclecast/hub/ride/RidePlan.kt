package com.spincyclecast.hub.ride

import com.spincyclecast.hub.storage.WorkoutFamily
import com.spincyclecast.hub.workout.WorkoutShape

/** The ride the wizard chose, before it starts. */
sealed interface RidePlan {
    /** No targets and no planned length. */
    data object FreeRide : RidePlan

    /**
     * A generated Workout; [nudgeWatts] adjusts Steady Watts for this ride
     * only. [shape] is one of [family]'s shapes; Endurance has none.
     */
    data class Workout(
        val family: WorkoutFamily,
        val lengthMinutes: Int,
        val nudgeWatts: Int,
        val shape: WorkoutShape? = null,
    ) : RidePlan
}
