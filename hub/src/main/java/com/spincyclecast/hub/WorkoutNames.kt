package com.spincyclecast.hub

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.spincyclecast.hub.storage.WorkoutFamily
import com.spincyclecast.hub.workout.WorkoutShape

/** The string resource of a Workout Family's name, for text built outside Compose. */
fun familyNameRes(family: WorkoutFamily): Int = when (family) {
    WorkoutFamily.Endurance -> R.string.family_endurance
    WorkoutFamily.Intervals -> R.string.family_intervals
    WorkoutFamily.Hills -> R.string.family_hills
    WorkoutFamily.Variance -> R.string.family_variance
}

/** A Workout Family's name, as the rider sees it. */
@Composable
fun familyName(family: WorkoutFamily): String = stringResource(familyNameRes(family))

/** A ride's family name, or Free Ride for a null [family]. */
@Composable
fun rideFamilyName(family: WorkoutFamily?): String =
    family?.let { familyName(it) } ?: stringResource(R.string.free_ride)

/** A Workout Shape's name, as the rider sees it. */
@Composable
fun shapeName(shape: WorkoutShape): String = stringResource(
    when (shape) {
        WorkoutShape.ShortIntervals -> R.string.shape_short_intervals
        WorkoutShape.ClassicIntervals -> R.string.shape_classic_intervals
        WorkoutShape.LongIntervals -> R.string.shape_long_intervals
        WorkoutShape.ShortClimbs -> R.string.shape_short_climbs
        WorkoutShape.SteadyClimbs -> R.string.shape_steady_climbs
        WorkoutShape.LongClimbs -> R.string.shape_long_climbs
        WorkoutShape.QuickSwings -> R.string.shape_quick_swings
        WorkoutShape.LongSwings -> R.string.shape_long_swings
        WorkoutShape.Surges -> R.string.shape_surges
    },
)

/** A Workout's name: its family, and its shape when it has one. */
@Composable
fun workoutName(family: WorkoutFamily, shape: WorkoutShape?): String =
    listOfNotNull(familyName(family), shape?.let { shapeName(it) }).joinToString(" · ")
