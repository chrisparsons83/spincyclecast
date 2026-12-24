package com.spincyclecast.hub

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.spincyclecast.design.CardShape
import com.spincyclecast.design.GlassCard
import com.spincyclecast.design.Palette
import com.spincyclecast.design.glass
import com.spincyclecast.hub.history.AverageWattsAndMaxHrChange
import com.spincyclecast.hub.history.RideComparison
import com.spincyclecast.hub.history.RideDetail
import com.spincyclecast.hub.history.SignalDevice
import com.spincyclecast.hub.history.WattsAtTargetHrChange
import com.spincyclecast.hub.storage.WorkoutFamily
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

/**
 * A finished ride in full (portrait), opened from History: its step profile
 * coloured by intensity with the watts and HR traces drawn over it (a Free
 * Ride has no step blocks), the Signal Lost gaps left empty and noted, a stats
 * grid and one comparison line against the previous ride of the same family.
 * Any ride can be deleted, after asking.
 */
@Composable
fun RideDetailScreen(
    detail: RideDetail,
    onBack: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ScreenOrientation(Orientation.Portrait)
    var confirmingDelete by rememberSaveable { mutableStateOf(false) }
    val dateFormat = DateTimeFormatter.ofPattern("EEE d MMM", LocalLocale.current.platformLocale)
    Surface(modifier.fillMaxSize(), color = Color.Transparent) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).windowInsetsPadding(ScreenBodyInsets).padding(PagePadding),
            verticalArrangement = Arrangement.spacedBy(CardGap),
        ) {
            ScreenHeader(
                detail.family?.let { workoutName(it, detail.shape) } ?: stringResource(R.string.free_ride),
                subtitle = detail.date.format(dateFormat),
                onBack = onBack,
            )
            // Only an answered offer is kept on a ride's detail, so this is one line saying what was decided.
            detail.steadyWattsOffer?.let { offer -> SectionCard { SteadyWattsOfferCard(offer, onAnswer = {}) } }
            SectionCard {
                RideChart(detail)
                SignalLostNotes(detail)
            }
            StatsGrid(detail)
            val estimatedSeconds = detail.summary.estimatedSeconds
            val family = detail.family
            val comparison = detail.comparison
            if (estimatedSeconds > 0 || (family != null && comparison != null)) {
                SectionCard {
                    if (estimatedSeconds > 0) {
                        Text(
                            stringResource(R.string.includes_estimated, estimatedSeconds),
                            style = MaterialTheme.typography.bodySmall,
                            color = Palette.TextSecondary,
                        )
                    }
                    if (family != null && comparison != null) ComparisonLine(comparison, family, dateFormat)
                }
            }
            // On glass, so the red reads over the backdrop's glows.
            TextButton(onClick = { confirmingDelete = true }, modifier = Modifier.fillMaxWidth().glass(CardShape)) {
                Text(stringResource(R.string.delete_ride), color = Palette.LostText)
            }
        }
    }
    if (confirmingDelete) {
        ConfirmDialog(
            title = stringResource(R.string.delete_ride_question),
            safeLabel = stringResource(R.string.cancel),
            destructiveLabel = stringResource(R.string.delete),
            onSafe = { confirmingDelete = false },
            onDestructive = {
                confirmingDelete = false
                onDelete()
            },
        )
    }
}

/**
 * The Workout's step blocks, if it had any, with the watts and HR traces over
 * them, each on its own scale: watts against the blocks' scale, HR from its
 * lowest to its highest. A trace is broken wherever readings are missing, and
 * a gap is lightly shaded, so a Signal Lost stretch stays empty.
 */
@Composable
private fun RideChart(detail: RideDetail) {
    val wattsColor = Palette.TextPrimary
    val gapColor = Palette.Lost
    val heartColor = Palette.HeartRate
    val steps = detail.steps
    val nudged = detail.nudgedSteadyWatts
    val showSteps = steps.isNotEmpty() && nudged != null
    val total = maxOf(detail.watts.size, detail.heartRates.size, steps.lastOrNull()?.endSecond ?: 0, 1)
    val peakWatts = detail.watts.filterNotNull().maxOrNull()
    val maxHeartRate = detail.heartRates.filterNotNull().maxOrNull()
    val topWatts = maxOf(
        peakWatts ?: 0,
        if (showSteps) steps.maxOf { it.watts.high } else 0,
        1,
    ).toDouble()
    val description = stringResource(if (showSteps) R.string.ride_chart_with_steps else R.string.ride_chart)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(Modifier.fillMaxWidth().height(CHART_HEIGHT).semantics { contentDescription = description }) {
            for (gap in detail.signalLostGaps) {
                drawRect(
                    gapColor,
                    topLeft = Offset(size.width * gap.startSecond / total, 0f),
                    size = Size((size.width * gap.seconds / total).coerceAtLeast(2f), size.height),
                    alpha = GAP_SHADE_ALPHA,
                )
            }
            if (showSteps) drawStepBlocks(steps, nudged, total, topWatts, STEP_BLOCK_ALPHA)
            drawTrace(detail.watts, total, wattsColor) { watts -> size.height * (1 - (watts / topWatts).toFloat()) }
            val lowHeartRate = detail.heartRates.filterNotNull().minOrNull()
            if (lowHeartRate != null && maxHeartRate != null) {
                val span = maxOf(maxHeartRate - lowHeartRate, 1)
                drawTrace(detail.heartRates, total, heartColor) { heartRate ->
                    size.height * (1 - TRACE_MARGIN - (1 - 2 * TRACE_MARGIN) * ((heartRate - lowHeartRate) / span.toFloat()))
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("0:00", style = MaterialTheme.typography.labelMedium)
            Text(formatDuration(total), style = MaterialTheme.typography.labelMedium)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            peakWatts?.let {
                Text(stringResource(R.string.chart_watts, it), style = MaterialTheme.typography.labelMedium, color = wattsColor)
            }
            maxHeartRate?.let {
                Text(stringResource(R.string.chart_heart_rate, it), style = MaterialTheme.typography.labelMedium, color = heartColor)
            }
        }
    }
}

/**
 * Draws [values], one per second, as a line at the height [heightOf] gives
 * each; the line stops at a missing second and starts again after it.
 */
private fun DrawScope.drawTrace(values: List<Int?>, totalSeconds: Int, color: Color, heightOf: DrawScope.(Int) -> Float) {
    val stroke = Stroke(width = 2.dp.toPx())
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

/** A line for each device that went quiet: how long in all, in how many gaps. */
@Composable
private fun SignalLostNotes(detail: RideDetail) {
    for (device in SignalDevice.entries) {
        val gaps = detail.signalLostGaps.filter { it.device == device }
        if (gaps.isEmpty()) continue
        Text(
            pluralStringResource(
                if (device == SignalDevice.Bike) R.plurals.signal_lost_bike else R.plurals.signal_lost_strap,
                gaps.size,
                gaps.size,
                formatDuration(gaps.sumOf { it.seconds }),
            ),
            style = MaterialTheme.typography.bodySmall,
            color = Palette.TextSecondary,
        )
    }
}

/** Time, work, watts, HR, time in band, Watts at Target HR (Endurance only) and videos, two to a row. */
@Composable
private fun StatsGrid(detail: RideDetail) {
    val summary = detail.summary
    val stats = buildList {
        add(stringResource(R.string.time) to formatDuration(summary.secondsRidden))
        add(stringResource(R.string.work) to "${summary.kilojoules.roundToInt()} kJ · ${summary.kilocalories.roundToInt()} kcal")
        add(stringResource(R.string.watts_avg_peak) to "${summary.averageWatts.rounded()} · ${summary.peakWatts ?: NO_VALUE} W")
        add(
            stringResource(R.string.heart_rate_avg_max) to
                "${summary.averageHeartRateBpm.rounded()} · ${summary.maxHeartRateBpm ?: NO_VALUE} bpm",
        )
        detail.timeInBand?.let {
            add(
                stringResource(R.string.time_in_band) to
                    stringResource(R.string.in_band_of, formatDuration(it.seconds), formatDuration(it.ofSeconds)),
            )
        }
        if (detail.family == WorkoutFamily.Endurance) {
            add(stringResource(R.string.watts_at_target_hr) to "${summary.wattsAtTargetHr.rounded()} W")
        }
        add(stringResource(R.string.videos) to detail.videos.toString())
    }
    Column(verticalArrangement = Arrangement.spacedBy(CardGap)) {
        for (row in stats.chunked(2)) {
            Row(horizontalArrangement = Arrangement.spacedBy(CardGap)) {
                for ((label, value) in row) {
                    StatCard(label, value, Modifier.weight(1f))
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun StatCard(label: String, value: String, modifier: Modifier = Modifier) {
    GlassCard(modifier) {
        Column(Modifier.fillMaxWidth().padding(CardPadding), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = Palette.TextSecondary)
            Text(value, style = MaterialTheme.typography.titleMedium)
        }
    }
}

/** The one line against the previous ride of the family: what changed in Watts at Target HR, or in average watts and max HR. */
@Composable
private fun ComparisonLine(comparison: RideComparison, family: WorkoutFamily, dateFormat: DateTimeFormatter) {
    val changes = when (comparison) {
        is WattsAtTargetHrChange -> listOf(stringResource(R.string.compare_watts_at_target_hr, formatChange(comparison.watts)))
        is AverageWattsAndMaxHrChange -> listOfNotNull(
            comparison.averageWatts?.let { stringResource(R.string.compare_average_watts, formatChange(it)) },
            comparison.maxHeartRate?.let { stringResource(R.string.compare_max_hr, formatChange(it)) },
        )
    }
    Text(
        stringResource(
            R.string.compare_vs_last,
            changes.joinToString(" · "),
            familyName(family),
            comparison.previousDate.format(dateFormat),
        ),
        style = MaterialTheme.typography.bodyMedium,
    )
}

private fun Double?.rounded(): String = this?.roundToInt()?.toString() ?: NO_VALUE

private val CHART_HEIGHT = 200.dp
private const val STEP_BLOCK_ALPHA = 0.5f
private const val GAP_SHADE_ALPHA = 0.15f

/** Room kept above and below the HR trace so it never runs along the chart's edges. */
private const val TRACE_MARGIN = 0.05f
