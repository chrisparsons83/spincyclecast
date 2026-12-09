package com.spincyclecast.hub

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import com.spincyclecast.design.intensityColor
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
    Canvas(modifier) { drawStepBlocks(steps, nudgedSteadyWatts, total, tallest) }
}

/**
 * [steps] as blocks across the width of a ride [totalSeconds] long, each as
 * tall as its target against [topWatts] at the top, coloured as [StepProfile] is.
 */
fun DrawScope.drawStepBlocks(
    steps: List<WorkoutStep>,
    nudgedSteadyWatts: Int,
    totalSeconds: Int,
    topWatts: Double,
    alpha: Float = 1f,
) {
    val gap = if (steps.size > 1) 1f else 0f
    for (step in steps) {
        val left = size.width * step.startSecond / totalSeconds
        val width = size.width * step.lengthSeconds / totalSeconds
        val height = size.height * (step.watts.middle / topWatts).toFloat()
        drawRect(
            color = intensityColor(step.watts.middle / nudgedSteadyWatts),
            topLeft = Offset(left, size.height - height),
            size = Size((width - gap).coerceAtLeast(1f), height),
            alpha = alpha,
        )
    }
}

private val WattBand.middle: Double get() = (low + high) / 2.0
