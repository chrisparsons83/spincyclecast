package com.spincyclecast.hub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.spincyclecast.design.CardShape
import com.spincyclecast.design.GlassCard
import com.spincyclecast.design.Palette
import com.spincyclecast.design.glass
import com.spincyclecast.hub.history.AverageWattsAndMaxHrChange
import com.spincyclecast.hub.history.RideComparison
import com.spincyclecast.hub.history.RideDetail
import com.spincyclecast.hub.history.WattsAtTargetHrChange
import com.spincyclecast.hub.storage.WorkoutFamily
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

/**
 * A finished ride in full (portrait), opened from History: its watts and HR
 * charts ([RideCharts]), a stats grid and one comparison line against the
 * previous ride of the same family. Any ride can be deleted, after asking.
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
            Modifier.verticalScroll(rememberScrollState()).windowInsetsPadding(ScreenBodyInsets).padding(PAGE_PADDING),
            verticalArrangement = Arrangement.spacedBy(CARD_GAP),
        ) {
            ScreenHeader(
                detail.family?.let { workoutName(it, detail.shape) } ?: stringResource(R.string.free_ride),
                subtitle = detail.date.format(dateFormat),
                onBack = onBack,
            )
            // Only an answered offer is kept on a ride's detail, so this is one line saying what was decided.
            detail.steadyWattsOffer?.let { offer -> SteadyWattsOfferCard(offer, onAnswer = {}) }
            RideCharts(detail.traces, detail.steps, detail.nudgedSteadyWatts)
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
    Column(verticalArrangement = Arrangement.spacedBy(CARD_GAP)) {
        for (row in stats.chunked(2)) {
            Row(horizontalArrangement = Arrangement.spacedBy(CARD_GAP)) {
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
        Column(Modifier.fillMaxWidth().padding(CARD_PADDING), verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
