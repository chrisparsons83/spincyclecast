package com.spincyclecast.hub

import androidx.annotation.PluralsRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.spincyclecast.design.Palette
import com.spincyclecast.design.withTabularFigures
import com.spincyclecast.hub.history.ChartScale
import com.spincyclecast.hub.history.RideTraces
import com.spincyclecast.hub.history.SignalDevice
import com.spincyclecast.hub.history.SignalLostGap
import com.spincyclecast.hub.history.heartRateScale
import com.spincyclecast.hub.history.wattsScale
import com.spincyclecast.hub.workout.WorkoutStep

/**
 * A finished ride's watts chart and then its HR chart, each in its own card, as
 * the ride summary and ride detail both show them. The two share one time axis:
 * a Workout's runs to its Planned Length, even when it was ended early, and a
 * Free Ride's to the time ridden. A chart with nothing to draw is left out.
 */
@Composable
internal fun RideCharts(traces: RideTraces, steps: List<WorkoutStep>, nudgedSteadyWatts: Int?) {
    val peakWatts = traces.watts.filterNotNull().maxOrNull()
    // The Steady Watts the step blocks are coloured against; null when there are none to draw.
    val blocksSteadyWatts = nudgedSteadyWatts?.takeIf { steps.isNotEmpty() }
    val wattsChartScale = if (peakWatts == null && blocksSteadyWatts == null) {
        null
    } else {
        wattsScale(peakWatts, blocksSteadyWatts?.let { steps.maxOf { step -> step.watts.high } })
    }
    val heartRates = traces.heartRates.filterNotNull()
    val maxHeartRate = heartRates.maxOrNull()
    val heartRateChartScale = maxHeartRate?.let { heartRateScale(heartRates.min(), it, traces.hrBand) }

    // Both plots start after the widest label on either, so a second sits at the same place on each.
    val measurer = rememberTextMeasurer()
    val labelStyle = axisLabelStyle()
    val widestLabel = listOfNotNull(wattsChartScale, heartRateChartScale)
        .flatMap { it.lines }
        .maxOfOrNull { measurer.measure(it.toString(), labelStyle).size.width } ?: 0
    val axis = TimeAxis(
        totalSeconds = maxOf(traces.watts.size, steps.lastOrNull()?.endSecond ?: 0, 1),
        startPx = widestLabel + with(LocalDensity.current) { LABEL_GAP.toPx() },
    )

    if (wattsChartScale != null) WattsChart(traces, steps, blocksSteadyWatts, peakWatts, wattsChartScale, axis)
    if (maxHeartRate != null && heartRateChartScale != null) HeartRateChart(traces, maxHeartRate, heartRateChartScale, axis)
}

/** The time axis the two charts share: how long it runs, and how far in from a chart's left edge it starts. */
private data class TimeAxis(val totalSeconds: Int, val startPx: Float)

@Composable
private fun axisLabelStyle() = MaterialTheme.typography.labelMedium.withTabularFigures().copy(color = Palette.TextSecondary)

/** Watts over the ride, drawn over a Workout's step blocks, which show even when the bike never reported. */
@Composable
private fun WattsChart(
    traces: RideTraces,
    steps: List<WorkoutStep>,
    blocksSteadyWatts: Int?,
    peakWatts: Int?,
    scale: ChartScale,
    axis: TimeAxis,
) {
    val lineColor = Palette.TextPrimary
    ChartCard(
        title = peakWatts?.let { stringResource(R.string.chart_watts, it) } ?: stringResource(R.string.chart_watts_no_peak),
        description = stringResource(if (blocksSteadyWatts != null) R.string.watts_chart_with_steps else R.string.watts_chart),
        scale = scale,
        axis = axis,
        gaps = traces.signalLostGaps.filter { it.device == SignalDevice.Bike },
        gapNote = R.plurals.signal_lost_bike,
    ) { heightOf ->
        if (blocksSteadyWatts != null) {
            drawStepBlocks(steps, blocksSteadyWatts, axis.totalSeconds, scale.high.toDouble(), STEP_BLOCK_ALPHA)
        }
        drawTrace(traces.watts, axis.totalSeconds, lineColor, heightOf)
    }
}

/** HR over the ride, over an Endurance ride's HR band. */
@Composable
private fun HeartRateChart(traces: RideTraces, maxHeartRate: Int, scale: ChartScale, axis: TimeAxis) {
    val band = traces.hrBand
    val lineColor = Palette.HeartRate
    ChartCard(
        title = stringResource(R.string.chart_heart_rate, maxHeartRate),
        description = stringResource(R.string.heart_rate_chart),
        scale = scale,
        axis = axis,
        gaps = traces.signalLostGaps.filter { it.device == SignalDevice.HrStrap },
        gapNote = R.plurals.signal_lost_strap,
    ) { heightOf ->
        if (band != null) {
            val top = heightOf(band.highBpm)
            drawRect(lineColor, Offset(0f, top), Size(size.width, heightOf(band.lowBpm) - top), alpha = HR_BAND_ALPHA)
        }
        drawTrace(traces.heartRates, axis.totalSeconds, lineColor, heightOf)
    }
}

/**
 * One chart under its [title]: faint lines at the [scale]'s round numbers,
 * labelled at the left, the [gaps] lightly shaded, then whatever [plot] draws,
 * which is given the height of each value. 0:00 and the end time sit under it,
 * and the note of how long its device was Signal Lost under those.
 */
@Composable
private fun ChartCard(
    title: String,
    description: String,
    scale: ChartScale,
    axis: TimeAxis,
    gaps: List<SignalLostGap>,
    @PluralsRes gapNote: Int,
    plot: DrawScope.(heightOf: (Int) -> Float) -> Unit,
) {
    val measurer = rememberTextMeasurer()
    val labelStyle = axisLabelStyle()
    val labels = scale.lines.map { it to measurer.measure(it.toString(), labelStyle) }
    val density = LocalDensity.current
    // Half a label above and below the plot, so a line at either edge keeps its whole label.
    val margin = labels.maxOf { (_, label) -> label.size.height } / 2f
    val lineColor = Palette.TextPrimary.copy(alpha = GRID_LINE_ALPHA)
    val gapColor = Palette.Lost
    SectionCard(title) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Canvas(Modifier.fillMaxWidth().height(CHART_HEIGHT).semantics { contentDescription = description }) {
                val plotHeight = size.height - 2 * margin
                val heightOf = { value: Int -> plotHeight * (1 - (value - scale.low) / (scale.high - scale.low).toFloat()) }
                // A label's middle sits on its line: the plot starts half a label down.
                for ((value, label) in labels) drawText(label, topLeft = Offset(0f, heightOf(value)))
                inset(left = axis.startPx, top = margin, right = 0f, bottom = margin) {
                    for ((value, _) in labels) {
                        drawLine(lineColor, Offset(0f, heightOf(value)), Offset(size.width, heightOf(value)), 1.dp.toPx())
                    }
                    for (gap in gaps) {
                        drawRect(
                            gapColor,
                            topLeft = Offset(size.width * gap.startSecond / axis.totalSeconds, 0f),
                            size = Size((size.width * gap.seconds / axis.totalSeconds).coerceAtLeast(2f), size.height),
                            alpha = GAP_SHADE_ALPHA,
                        )
                    }
                    plot(heightOf)
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(start = with(density) { axis.startPx.toDp() }),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("0:00", style = labelStyle)
                Text(formatDuration(axis.totalSeconds), style = labelStyle)
            }
        }
        if (gaps.isNotEmpty()) {
            Text(
                pluralStringResource(gapNote, gaps.size, gaps.size, formatDuration(gaps.sumOf { it.seconds })),
                style = MaterialTheme.typography.bodySmall,
                color = Palette.TextSecondary,
            )
        }
    }
}

/**
 * Draws [values], one per second, as a line at the height [heightOf] gives
 * each; the line stops at a missing second and starts again after it.
 */
private fun DrawScope.drawTrace(values: List<Int?>, totalSeconds: Int, color: Color, heightOf: (Int) -> Float) {
    val stroke = Stroke(width = 1.5.dp.toPx())
    val path = Path()
    var runStart = -1
    fun finishRun(end: Int) {
        // A lone second has no line to draw, so it is a dot.
        if (runStart >= 0 && end - runStart == 1) {
            drawCircle(color, radius = 1.5.dp.toPx(), center = Offset(size.width * runStart / totalSeconds, heightOf(values[runStart]!!)))
        }
        runStart = -1
    }
    values.forEachIndexed { second, value ->
        if (value == null) {
            finishRun(second)
            return@forEachIndexed
        }
        val point = Offset(size.width * second / totalSeconds, heightOf(value))
        if (runStart < 0) {
            runStart = second
            path.moveTo(point.x, point.y)
        } else {
            path.lineTo(point.x, point.y)
        }
    }
    finishRun(values.size)
    drawPath(path, color, style = stroke)
}

private val CHART_HEIGHT = 140.dp
private val LABEL_GAP = 6.dp
private const val STEP_BLOCK_ALPHA = 0.5f
private const val GAP_SHADE_ALPHA = 0.15f
private const val HR_BAND_ALPHA = 0.18f
private const val GRID_LINE_ALPHA = 0.15f
