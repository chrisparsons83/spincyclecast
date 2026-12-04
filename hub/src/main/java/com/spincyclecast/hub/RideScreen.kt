package com.spincyclecast.hub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import com.spincyclecast.hub.telemetry.ConnectionState
import java.util.Locale

/** The Ride Screen (landscape) for a ride being recorded. */
@Composable
fun RideScreen(
    recorder: RideRecorder,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onEndRide: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val numbers by recorder.live.collectAsStateWithLifecycle()
    val secondsRidden by recorder.secondsRidden.collectAsStateWithLifecycle()
    val paused by recorder.paused.collectAsStateWithLifecycle()
    RideScreen(numbers, secondsRidden, paused, onPause, onResume, onEndRide, modifier)
}

/**
 * Large controls with the live numbers kept to one compact row, since the
 * rider watches the TV. Pause / Resume is the largest button, with a PAUSED chip
 * while paused. Keeps the display on.
 */
@Composable
fun RideScreen(
    numbers: LiveNumbers,
    secondsRidden: Int,
    paused: Boolean,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onEndRide: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ScreenOrientation(Orientation.Landscape)
    KeepScreenOn()
    var confirmingEnd by rememberSaveable { mutableStateOf(false) }
    Surface(modifier.fillMaxSize()) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                Readout(stringResource(R.string.watts), numbers.watts?.toString())
                Readout(stringResource(R.string.heart_rate), numbers.heartRateBpm?.toString())
                Readout(stringResource(R.string.cadence), numbers.cadenceRpm?.let { String.format(Locale.US, "%.0f", it) })
                Readout(stringResource(R.string.knob), numbers.resistance?.toString())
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
    if (confirmingEnd) {
        EndRideDialog(
            onKeepRiding = { confirmingEnd = false },
            onEnd = {
                confirmingEnd = false
                onEndRide()
            },
        )
    }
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
private fun EndRideDialog(onKeepRiding: () -> Unit, onEnd: () -> Unit) {
    AlertDialog(
        onDismissRequest = onKeepRiding,
        title = { Text(stringResource(R.string.end_ride_question), style = MaterialTheme.typography.headlineMedium) },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Button(onClick = onKeepRiding, modifier = Modifier.weight(1f).height(72.dp)) {
                    Text(stringResource(R.string.keep_riding), style = MaterialTheme.typography.titleLarge)
                }
                Button(
                    onClick = onEnd,
                    modifier = Modifier.weight(1f).height(72.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) {
                    Text(stringResource(R.string.end), style = MaterialTheme.typography.titleLarge)
                }
            }
        },
    )
}

@Composable
private fun Readout(label: String, value: String?) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value ?: NO_VALUE, style = MaterialTheme.typography.displaySmall)
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

@Preview(widthDp = 800, heightDp = 360)
@Composable
private fun RideScreenPreview() {
    MaterialTheme {
        RideScreen(
            LiveNumbers(
                watts = 135, cadenceRpm = 88.5, resistance = 30, heartRateBpm = 124,
                bike = ConnectionState.Connected, hrStrap = ConnectionState.Connected,
            ),
            secondsRidden = 1234,
            paused = true,
            onPause = {},
            onResume = {},
            onEndRide = {},
        )
    }
}
