package com.spincyclecast.hub

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.spincyclecast.design.Palette
import com.spincyclecast.design.SecondaryButton
import com.spincyclecast.hub.debug.ReplayRide
import com.spincyclecast.hub.debug.TelemetrySourceChoice
import com.spincyclecast.hub.storage.RideMode
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Debug settings (portrait): the coding agent's door to a simulated or
 * replayed Telemetry Source on the Sandbox, the Sandbox reset and the summary
 * rebuild (ADR 0002, ADR 0003).
 */
@Composable
fun DebugScreen(
    state: DebugUiState,
    onChoose: (TelemetrySourceChoice) -> Unit,
    onResetSandbox: () -> Unit,
    onRecomputeAllSummaries: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ScreenOrientation(Orientation.Portrait)
    val busy = state.debug.busy
    val selectedReplay = state.debug.choice as? TelemetrySourceChoice.Replay
    val replayTarget = selectedReplay?.rideId ?: state.debug.replayRides.firstOrNull()?.rideId
    Surface(modifier.fillMaxSize(), color = Color.Transparent) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).windowInsetsPadding(ScreenBodyInsets).padding(PagePadding),
            verticalArrangement = Arrangement.spacedBy(CardGap),
        ) {
            ScreenHeader(stringResource(R.string.debug_settings), onBack = onBack, backEnabled = !busy)
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())

            SectionCard(title = stringResource(R.string.telemetry_source)) {
                SourceOption(
                    selected = state.debug.choice == TelemetrySourceChoice.Real,
                    label = stringResource(R.string.telemetry_source_real),
                    enabled = !busy,
                    onClick = { onChoose(TelemetrySourceChoice.Real) },
                )
                SourceOption(
                    selected = state.debug.choice == TelemetrySourceChoice.Simulated,
                    label = stringResource(R.string.telemetry_source_simulated),
                    enabled = !busy,
                    onClick = { onChoose(TelemetrySourceChoice.Simulated) },
                )
                SourceOption(
                    selected = selectedReplay != null,
                    label = stringResource(R.string.telemetry_source_replay),
                    enabled = !busy && replayTarget != null,
                    onClick = { replayTarget?.let { onChoose(TelemetrySourceChoice.Replay(it)) } },
                )
                Text(
                    stringResource(R.string.telemetry_source_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = Palette.TextSecondary,
                )
                Text(
                    stringResource(
                        if (state.debug.choice.usesSandbox) R.string.using_sandbox else R.string.using_real_database,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }

            SectionCard(title = stringResource(R.string.replay_ride)) {
                if (state.debug.replayRides.isEmpty()) {
                    Text(
                        stringResource(R.string.no_recorded_rides),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Palette.TextSecondary,
                    )
                } else {
                    state.debug.replayRides.forEach { ride ->
                        ReplayRideOption(
                            ride = ride,
                            selected = selectedReplay?.rideId == ride.rideId,
                            enabled = !busy,
                            onClick = { onChoose(TelemetrySourceChoice.Replay(ride.rideId)) },
                        )
                    }
                }
            }

            SectionCard {
                SecondaryButton(onClick = onResetSandbox, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.reset_sandbox))
                }
                SecondaryButton(onClick = onRecomputeAllSummaries, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.recompute_all_summaries))
                }
                state.message?.let { message ->
                    Text(message, style = MaterialTheme.typography.bodyMedium, color = Palette.TextSecondary)
                }
            }
        }
    }
}

@Composable
private fun SourceOption(selected: Boolean, label: String, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick, enabled = enabled)
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun ReplayRideOption(ride: ReplayRide, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick, enabled = enabled)
        Column {
            Text(ride.startedAt.rideTime(), style = MaterialTheme.typography.bodyMedium)
            Text(
                "${formatDuration(ride.secondsRidden)} · " +
                    stringResource(if (ride.mode == RideMode.FreeRide) R.string.free_ride else R.string.workout),
                style = MaterialTheme.typography.bodySmall,
                color = Palette.TextSecondary,
            )
        }
    }
}

private fun Instant.rideTime(): String =
    DateTimeFormatter.ofPattern("MMM d, h:mm a", Locale.getDefault()).withZone(ZoneId.systemDefault()).format(this)
