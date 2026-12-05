package com.spincyclecast.hub

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.spincyclecast.hub.ride.LiveNumbers
import com.spincyclecast.hub.ride.RideRecorder
import com.spincyclecast.hub.ride.SignalState
import com.spincyclecast.hub.ride.stepReadout
import com.spincyclecast.hub.telemetry.ConnectionState
import com.spincyclecast.hub.workout.CadenceBand
import com.spincyclecast.hub.workout.StepKind
import com.spincyclecast.hub.workout.WattBand
import com.spincyclecast.hub.workout.WorkoutStep
import java.util.Locale

/** The Ride Screen (landscape) for a ride being recorded. */
@Composable
fun RideScreen(
    recorder: RideRecorder,
    steps: List<WorkoutStep>,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onEndRide: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val numbers by recorder.live.collectAsStateWithLifecycle()
    val secondsRidden by recorder.secondsRidden.collectAsStateWithLifecycle()
    val paused by recorder.paused.collectAsStateWithLifecycle()
    val signal by recorder.signal.collectAsStateWithLifecycle()
    RideScreen(numbers, secondsRidden, paused, signal, steps, onPause, onResume, onEndRide, modifier)
}

/**
 * Large controls with the live numbers kept to one compact row, since the
 * rider watches the TV. Pause / Resume is the largest button, with a PAUSED chip
 * while paused. A full-width bar warns when the bike or HR Strap is Signal Lost, and
 * that device's numbers show no value with a small red mark. A Workout adds a
 * one-line step readout. Keeps the display on.
 */
@Composable
fun RideScreen(
    numbers: LiveNumbers,
    secondsRidden: Int,
    paused: Boolean,
    signal: SignalState,
    steps: List<WorkoutStep>,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onEndRide: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ScreenOrientation(Orientation.Landscape)
    KeepScreenOn()
    var confirmingEnd by rememberSaveable { mutableStateOf(false) }
    Surface(modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            SignalBanner(signal)
            Column(
                Modifier.weight(1f).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                if (steps.isNotEmpty()) StepReadoutLine(steps, secondsRidden)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    Readout(stringResource(R.string.watts), numbers.watts?.toString(), lost = signal.bikeLost)
                    Readout(
                        label = stringResource(if (signal.hrStrapLost) R.string.no_hr else R.string.heart_rate),
                        value = numbers.heartRateBpm?.toString(),
                        lost = signal.hrStrapLost,
                    )
                    Readout(
                        stringResource(R.string.cadence),
                        numbers.cadenceRpm?.let { String.format(Locale.US, "%.0f", it) },
                        lost = signal.bikeLost,
                    )
                    Readout(stringResource(R.string.knob), numbers.resistance?.toString(), lost = signal.bikeLost)
                    Readout(stringResource(R.string.elapsed), formatDuration(secondsRidden))
                    if (paused) PausedChip()
                }
                Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Button(
                        onClick = if (paused) onResume else onPause,
                        modifier = Modifier.weight(2f).fillMaxHeight(),
                    ) {
                        Text(
                            stringResource(if (paused) R.string.resume else R.string.pause),
                            style = MaterialTheme.typography.displayMedium,
                        )
                    }
                    OutlinedButton(onClick = { confirmingEnd = true }, modifier = Modifier.weight(1f).fillMaxHeight()) {
                        Text(stringResource(R.string.end_ride), style = MaterialTheme.typography.headlineMedium)
                    }
                }
            }
        }
    }
    if (confirmingEnd) {
        ConfirmDialog(
            title = stringResource(R.string.end_ride_question),
            safeLabel = stringResource(R.string.keep_riding),
            destructiveLabel = stringResource(R.string.end),
            onSafe = { confirmingEnd = false },
            onDestructive = {
                confirmingEnd = false
                onEndRide()
            },
            buttonHeight = 72.dp,
        )
    }
}

@Composable
private fun SignalBanner(signal: SignalState) {
    val message = signalBannerText(signal) ?: return
    val lost = signal.isLost
    Surface(
        color = if (lost) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primaryContainer,
        contentColor = if (lost) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            message,
            Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
    }
}

/** What the bar says, the loudest problem first; null when every signal is fine. */
@Composable
private fun signalBannerText(signal: SignalState): String? = when {
    signal.bikeLost && signal.hrStrapLost && signal.autoPaused -> stringResource(R.string.signal_lost_both_paused)
    signal.bikeLost && signal.hrStrapLost && signal.bikeAutoPauseInSeconds != null ->
        stringResource(R.string.signal_lost_both_pausing, signal.bikeAutoPauseInSeconds)
    signal.bikeLost && signal.hrStrapLost -> stringResource(R.string.signal_lost_both)
    signal.bikeLost && signal.autoPaused -> stringResource(R.string.signal_lost_bike_paused)
    signal.bikeLost -> signal.bikeAutoPauseInSeconds?.let { stringResource(R.string.signal_lost_bike_pausing, it) }
        ?: stringResource(R.string.signal_lost_bike)
    signal.hrStrapLost -> stringResource(R.string.signal_lost_hr)
    signal.bikeBack && signal.hrStrapBack -> stringResource(R.string.both_back)
    signal.bikeBack -> stringResource(R.string.bike_back)
    signal.hrStrapBack -> stringResource(R.string.hr_strap_back)
    else -> null
}

/** The step being ridden, its watt band and the time left in it; once the steps are done, says so. */
@Composable
private fun StepReadoutLine(steps: List<WorkoutStep>, secondsRidden: Int) {
    val readout = stepReadout(steps, secondsRidden)
    Text(
        if (readout == null) {
            stringResource(R.string.workout_complete)
        } else {
            stringResource(
                R.string.step_readout,
                stepName(readout.kind),
                formatWattBand(readout.watts),
                formatDuration(readout.secondsLeft),
            )
        },
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Bold,
    )
}

@Composable
private fun PausedChip() {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = MaterialTheme.shapes.small,
    ) {
        Text(
            stringResource(R.string.paused),
            Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun Readout(label: String, value: String?, lost: Boolean = false) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(value ?: NO_VALUE, style = MaterialTheme.typography.displaySmall)
            if (lost) {
                Box(
                    Modifier
                        .padding(start = 4.dp)
                        .size(8.dp)
                        .background(MaterialTheme.colorScheme.error, CircleShape),
                )
            }
        }
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

@Preview(widthDp = 800, heightDp = 360)
@Composable
private fun RideScreenPreview() {
    MaterialTheme {
        RideScreen(
            LiveNumbers(
                watts = 135, cadenceRpm = 88.5, resistance = 30, heartRateBpm = null,
                bike = ConnectionState.Connected, hrStrap = ConnectionState.Connected,
            ),
            secondsRidden = 1234,
            paused = false,
            signal = SignalState(hrStrapLost = true),
            steps = listOf(WorkoutStep(0, 3600, StepKind.EnduranceBlock, WattBand(133, 147), CadenceBand(80, 95))),
            onPause = {},
            onResume = {},
            onEndRide = {},
        )
    }
}
