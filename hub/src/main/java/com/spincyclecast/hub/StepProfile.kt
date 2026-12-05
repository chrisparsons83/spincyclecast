package com.spincyclecast.hub

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.stringResource
import com.spincyclecast.hub.workout.StepKind
import com.spincyclecast.hub.workout.WattBand
import com.spincyclecast.hub.workout.WorkoutStep

/**
 * A Workout's steps as blocks, each as wide as it is long and as tall as its
 * target, coloured by intensity from blue (easy) to orange and red (hard)
 * relative to the Steady Watts the ride was scaled from, [nudgedSteadyWatts].
 */
@Composable
fun StepProfile(steps: List<WorkoutStep>, nudgedSteadyWatts: Int, modifier: Modifier = Modifier) {
    val total = steps.lastOrNull()?.endSecond ?: return
    val tallest = steps.maxOf { it.watts.middle }
    Canvas(modifier) {
        val gap = if (steps.size > 1) 1f else 0f
        for (step in steps) {
            val left = size.width * step.startSecond / total
            val width = size.width * step.lengthSeconds / total
            val height = size.height * (step.watts.middle / tallest).toFloat()
            drawRect(
                color = intensityColor(step.watts.middle / nudgedSteadyWatts),
                topLeft = Offset(left, size.height - height),
                size = Size((width - gap).coerceAtLeast(1f), height),
            )
        }
    }
}

/** Blue below about 65% of Steady Watts through to red from about 140%. */
fun intensityColor(fractionOfSteadyWatts: Double): Color {
    val stops = INTENSITY_STOPS
    if (fractionOfSteadyWatts <= stops.first().first) return stops.first().second
    for ((lower, upper) in stops.zipWithNext()) {
        if (fractionOfSteadyWatts <= upper.first) {
            val t = ((fractionOfSteadyWatts - lower.first) / (upper.first - lower.first)).toFloat()
            return lerp(lower.second, upper.second, t)
        }
    }
    return stops.last().second
}

private val INTENSITY_STOPS = listOf(
    0.65 to Color(0xFF3B7DD8),
    0.85 to Color(0xFF35B6D4),
    1.0 to Color(0xFFF2C14E),
    1.2 to Color(0xFFF08A3C),
    1.4 to Color(0xFFD9443A),
)

private val WattBand.middle: Double get() = (low + high) / 2.0

/** A step's name, as the rider sees it. */
@Composable
fun stepName(kind: StepKind): String = stringResource(
    when (kind) {
        StepKind.WarmUp -> R.string.step_warm_up
        StepKind.EnduranceBlock -> R.string.step_endurance
        StepKind.CoolDown -> R.string.step_cool_down
    },
)

/** A watt band as the rider reads it: watts, never percentages. */
fun formatWattBand(band: WattBand): String = "${band.low}–${band.high} W"
