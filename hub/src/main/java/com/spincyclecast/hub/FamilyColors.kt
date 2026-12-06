package com.spincyclecast.hub

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.spincyclecast.hub.storage.WorkoutFamily

/** The colour a Workout Family is drawn in on History; a Free Ride (null) is neutral. */
@Composable
fun familyColor(family: WorkoutFamily?): Color = when (family) {
    WorkoutFamily.Endurance -> Color(0xFF3B7DD8)
    WorkoutFamily.Intervals -> Color(0xFFD9443A)
    WorkoutFamily.Hills -> Color(0xFFF08A3C)
    WorkoutFamily.Variance -> Color(0xFF8E5CC4)
    null -> MaterialTheme.colorScheme.outline
}
