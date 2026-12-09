package com.spincyclecast.hub

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.spincyclecast.design.Palette
import com.spincyclecast.hub.storage.WorkoutFamily

/** The colour a Workout Family is drawn in on History; a Free Ride (null) is neutral. */
@Composable
fun familyColor(family: WorkoutFamily?): Color = when (family) {
    WorkoutFamily.Endurance -> Palette.Endurance
    WorkoutFamily.Intervals -> Palette.Intervals
    WorkoutFamily.Hills -> Palette.Hills
    WorkoutFamily.Variance -> Palette.Variance
    null -> MaterialTheme.colorScheme.outline
}
