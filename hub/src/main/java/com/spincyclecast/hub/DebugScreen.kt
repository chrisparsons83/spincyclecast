package com.spincyclecast.hub

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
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
    Surface(modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.debug_settings),
                    style = MaterialTheme.typography.headlineLarge,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onBack) { Text(stringResource(R.string.back)) }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())

            Text(stringResource(R.string.telemetry_source), style = MaterialTheme.typography.titleMedium)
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
            val selectedReplay = state.debug.choice as? TelemetrySourceChoice.Replay
            val replayTarget = selectedReplay?.rideId ?: state.debug.replayRides.firstOrNull()?.rideId
            SourceOption(
                selected = selectedReplay != null,
                label = stringResource(R.string.telemetry_source_replay),
                enabled = !busy && replayTarget != null,
                onClick = { replayTarget?.let { onChoose(TelemetrySourceChoice.Replay(it)) } },
            )
            Text(
                stringResource(R.string.telemetry_source_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                stringResource(
                    if (state.debug.choice == TelemetrySourceChoice.Real) R.string.using_real_database else R.string.using_sandbox,
                ),
                style = MaterialTheme.typography.bodyMedium,
            )

            Text(stringResource(R.string.replay_ride), style = MaterialTheme.typography.titleMedium)
            if (state.debug.replayRides.isEmpty()) {
                Text(
                    stringResource(R.string.no_recorded_rides),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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

            OutlinedButton(onClick = onResetSandbox, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.reset_sandbox))
            }
            Button(onClick = onRecomputeAllSummaries, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.recompute_all_summaries))
            }
            state.message?.let { message ->
                Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
        Text(label, style = MaterialTheme.typography.bodyLarge)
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
            Text(ride.startedAt.rideTime(), style = MaterialTheme.typography.bodyLarge)
            Text(
                "${formatDuration(ride.secondsRidden)} · " +
                    stringResource(if (ride.mode == RideMode.FreeRide) R.string.free_ride else R.string.workout),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun Instant.rideTime(): String =
    DateTimeFormatter.ofPattern("MMM d, h:mm a", Locale.getDefault()).withZone(ZoneId.systemDefault()).format(this)
