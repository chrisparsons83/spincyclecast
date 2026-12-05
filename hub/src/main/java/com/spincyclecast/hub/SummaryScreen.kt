package com.spincyclecast.hub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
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
import com.spincyclecast.hub.storage.WorkoutFamily
import com.spincyclecast.hub.workout.CadenceBand
import com.spincyclecast.hub.workout.StepKind
import com.spincyclecast.hub.workout.WattBand
import com.spincyclecast.hub.workout.WorkoutShape
import com.spincyclecast.hub.workout.WorkoutStep
import kotlin.math.roundToInt

/**
 * How the ride just ended went (portrait); Done goes back to the start. A ride
 * under five minutes is offered for discard first, and any ride can be deleted.
 * A Workout adds its step profile and each step's time in band.
 */
@Composable
fun SummaryScreen(
    summary: RideSummary,
    offersDiscard: Boolean,
    workoutFamily: WorkoutFamily?,
    workoutShape: WorkoutShape?,
    steps: List<WorkoutStep>,
    nudgedSteadyWatts: Int?,
    onDone: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ScreenOrientation(Orientation.Portrait)
    var confirmingDiscard by rememberSaveable { mutableStateOf(offersDiscard) }
    var confirmingDelete by rememberSaveable { mutableStateOf(false) }
    Surface(modifier.fillMaxSize()) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Text(stringResource(R.string.ride_summary), style = MaterialTheme.typography.headlineLarge)
            Text(
                if (workoutFamily == null) stringResource(R.string.free_ride) else workoutName(workoutFamily, workoutShape),
                style = MaterialTheme.typography.titleLarge,
            )
            Stat(stringResource(R.string.time), formatDuration(summary.secondsRidden))
            Stat(
                stringResource(R.string.work),
                "${summary.kilojoules.roundToInt()} kJ · ${summary.kilocalories.roundToInt()} kcal",
            )
            if (summary.estimatedSeconds > 0) {
                Text(
                    stringResource(R.string.includes_estimated, summary.estimatedSeconds),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Stat(
                stringResource(R.string.watts_avg_peak),
                "${summary.averageWatts.rounded()} · ${summary.peakWatts ?: NO_VALUE} W",
            )
            Stat(
                stringResource(R.string.heart_rate_avg_max),
                "${summary.averageHeartRateBpm.rounded()} · ${summary.maxHeartRateBpm ?: NO_VALUE} bpm",
            )
            Stat(stringResource(R.string.cadence_avg), "${summary.averageCadenceRpm.rounded()} rpm")
            if (steps.isNotEmpty() && nudgedSteadyWatts != null) {
                StepProfile(steps, nudgedSteadyWatts, Modifier.fillMaxWidth().height(96.dp))
                Text(stringResource(R.string.time_in_band), style = MaterialTheme.typography.titleMedium)
                steps.forEachIndexed { index, step ->
                    val inBand = summary.stepSecondsInBand.getOrNull(index) ?: 0
                    Stat(
                        "${stepName(step.kind)} · ${formatWattBand(step.watts)}",
                        stringResource(R.string.in_band_of, formatDuration(inBand), formatDuration(step.lengthSeconds)),
                    )
                }
            }
            Button(onClick = onDone, modifier = Modifier.fillMaxWidth().height(64.dp)) {
                Text(stringResource(R.string.done), style = MaterialTheme.typography.titleLarge)
            }
            TextButton(onClick = { confirmingDelete = true }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.delete_ride), color = MaterialTheme.colorScheme.error)
            }
        }
    }
    if (confirmingDiscard) {
        ConfirmDialog(
            title = stringResource(R.string.discard_ride_question),
            safeLabel = stringResource(R.string.save),
            destructiveLabel = stringResource(R.string.discard),
            onSafe = { confirmingDiscard = false },
            onDestructive = {
                confirmingDiscard = false
                onDelete()
            },
        )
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
                estimatedSeconds = 12, stepSecondsInBand = listOf(470, 2700, 295),
            ),
            offersDiscard = false,
            workoutFamily = WorkoutFamily.Endurance,
            workoutShape = null,
            steps = listOf(
                WorkoutStep(0, 480, StepKind.WarmUp, WattBand(77, 91), CadenceBand(80, 95)),
                WorkoutStep(480, 3300, StepKind.EnduranceBlock, WattBand(133, 147), CadenceBand(80, 95)),
                WorkoutStep(3300, 3600, StepKind.CoolDown, WattBand(77, 91), CadenceBand(80, 95)),
            ),
            nudgedSteadyWatts = 140,
            onDone = {},
            onDelete = {},
        )
    }
}
