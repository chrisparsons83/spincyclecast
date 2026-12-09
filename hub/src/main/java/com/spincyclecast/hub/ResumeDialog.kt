package com.spincyclecast.hub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.spincyclecast.hub.ride.ResumableRide
import com.spincyclecast.hub.storage.RideMode
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * Asks what to do with a ride the app died during, showing what the ride was
 * and where it stopped. There is no way past it but the three choices: Resume
 * is the primary one, End & save keeps it, and Discard removes it.
 */
@Composable
fun ResumeDialog(
    ride: ResumableRide,
    onResume: () -> Unit,
    onEndAndSave: () -> Unit,
    onDiscard: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = {},
        modifier = Modifier.safeDrawingPadding(),
        title = { Text(stringResource(R.string.resume_your_ride), style = MaterialTheme.typography.headlineMedium) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(rideName(ride), style = MaterialTheme.typography.titleLarge)
                Text(
                    stringResource(R.string.ride_stopped_at, formatDuration(ride.secondsRidden), stoppedWhen(ride)),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        },
        confirmButton = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onResume, modifier = Modifier.fillMaxWidth().height(64.dp)) {
                    Text(stringResource(R.string.resume), style = MaterialTheme.typography.titleLarge)
                }
                OutlinedButton(onClick = onEndAndSave, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                    Text(stringResource(R.string.end_and_save), style = MaterialTheme.typography.titleMedium)
                }
                TextButton(onClick = onDiscard, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        stringResource(R.string.discard),
                        Modifier.padding(vertical = 4.dp),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
    )
}

@Composable
private fun rideName(ride: ResumableRide): String = when (ride.mode) {
    RideMode.FreeRide -> stringResource(R.string.free_ride)
    RideMode.Workout -> ride.workoutFamily?.let { workoutName(it, ride.workoutShape) } ?: stringResource(R.string.workout)
}

/** Where the ride stopped, with its date, since the app may not be opened for days. */
private fun stoppedWhen(ride: ResumableRide): String =
    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
        .withZone(ZoneId.of(ride.timeZone))
        .format(ride.stoppedAt)
