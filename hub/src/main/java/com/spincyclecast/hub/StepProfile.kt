package com.spincyclecast.hub

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp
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
    val gap = if (steps.size > 1) BLOCK_GAP.toPx() else 0f
    val corner = CornerRadius(BLOCK_CORNER.toPx())
    for (step in steps) {
        val left = size.width * step.startSecond / totalSeconds
        val width = size.width * step.lengthSeconds / totalSeconds
        val height = size.height * (step.watts.middle / topWatts).toFloat()
        val color = intensityColor(step.watts.middle / nudgedSteadyWatts)
        val top = size.height - height
        // Full colour at the top fading toward the base, so long blocks don't read as slabs.
        drawRoundRect(
            brush = Brush.verticalGradient(listOf(color, color.copy(alpha = BLOCK_BASE_ALPHA)), startY = top, endY = size.height),
            topLeft = Offset(left, top),
            size = Size((width - gap).coerceAtLeast(1f), height),
            cornerRadius = corner,
            alpha = alpha,
        )
    }
}

private val BLOCK_GAP = 2.dp
private val BLOCK_CORNER = 2.dp
private const val BLOCK_BASE_ALPHA = 0.55f

private val WattBand.middle: Double get() = (low + high) / 2.0
