package com.spincyclecast.hub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.spincyclecast.hub.ride.RideSummary
import kotlin.math.roundToInt

/**
 * How the ride just ended went (portrait); Done goes back to the start. A ride
 * under five minutes is offered for discard first, and any ride can be deleted.
 */
@Composable
fun SummaryScreen(
    summary: RideSummary,
    askToDiscard: Boolean,
    onDone: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ScreenOrientation(Orientation.Portrait)
    var confirmingDiscard by rememberSaveable { mutableStateOf(askToDiscard) }
    var confirmingDelete by rememberSaveable { mutableStateOf(false) }
    Surface(modifier.fillMaxSize()) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Text(stringResource(R.string.ride_summary), style = MaterialTheme.typography.headlineLarge)
            Stat(stringResource(R.string.time), formatDuration(summary.secondsRidden))
            Stat(
                stringResource(R.string.work),
                "${summary.kilojoules.roundToInt()} kJ · ${summary.kilocalories.roundToInt()} kcal",
            )
            Stat(
                stringResource(R.string.watts_avg_peak),
                "${summary.averageWatts.rounded()} · ${summary.peakWatts ?: NO_VALUE} W",
            )
            Stat(
                stringResource(R.string.heart_rate_avg_max),
                "${summary.averageHeartRateBpm.rounded()} · ${summary.maxHeartRateBpm ?: NO_VALUE} bpm",
            )
            Stat(stringResource(R.string.cadence_avg), "${summary.averageCadenceRpm.rounded()} rpm")
            Button(onClick = onDone, modifier = Modifier.fillMaxWidth().height(64.dp)) {
                Text(stringResource(R.string.done), style = MaterialTheme.typography.titleLarge)
            }
            TextButton(onClick = { confirmingDelete = true }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.delete_ride), color = MaterialTheme.colorScheme.error)
            }
        }
    }
    if (confirmingDiscard) {
        DiscardRideDialog(
            onDiscard = {
                confirmingDiscard = false
                onDelete()
            },
            onSave = { confirmingDiscard = false },
        )
    }
    if (confirmingDelete) {
        DeleteRideDialog(
            onDelete = {
                confirmingDelete = false
                onDelete()
            },
            onCancel = { confirmingDelete = false },
        )
    }
}

@Composable
private fun DiscardRideDialog(onDiscard: () -> Unit, onSave: () -> Unit) {
    AlertDialog(
        onDismissRequest = onSave,
        title = { Text(stringResource(R.string.discard_ride_question), style = MaterialTheme.typography.headlineMedium) },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Button(
                    onClick = onDiscard,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.weight(1f).height(64.dp),
                ) {
                    Text(stringResource(R.string.discard), style = MaterialTheme.typography.titleLarge)
                }
                Button(onClick = onSave, modifier = Modifier.weight(1f).height(64.dp)) {
                    Text(stringResource(R.string.save), style = MaterialTheme.typography.titleLarge)
                }
            }
        },
    )
}

@Composable
private fun DeleteRideDialog(onDelete: () -> Unit, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.delete_ride_question), style = MaterialTheme.typography.headlineMedium) },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Button(
                    onClick = onDelete,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.weight(1f).height(64.dp),
                ) {
                    Text(stringResource(R.string.delete), style = MaterialTheme.typography.titleLarge)
                }
                Button(onClick = onCancel, modifier = Modifier.weight(1f).height(64.dp)) {
                    Text(stringResource(R.string.cancel), style = MaterialTheme.typography.titleLarge)
                }
            }
        },
    )
}

@Composable
private fun Stat(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.titleMedium)
        Text(value, style = MaterialTheme.typography.titleLarge)
    }
}

private fun Double?.rounded(): String = this?.roundToInt()?.toString() ?: NO_VALUE

@Preview(widthDp = 360, heightDp = 720)
@Composable
private fun SummaryScreenPreview() {
    MaterialTheme {
        SummaryScreen(
            RideSummary(
                secondsRidden = 2735, kilojoules = 342.0, kilocalories = 340.6, averageWatts = 125.2, peakWatts = 151,
                averageHeartRateBpm = 123.6, maxHeartRateBpm = 131, averageCadenceRpm = 86.4,
            ),
            askToDiscard = false,
            onDone = {},
            onDelete = {},
        )
    }
}
