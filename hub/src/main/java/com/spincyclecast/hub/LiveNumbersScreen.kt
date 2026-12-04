package com.spincyclecast.hub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.spincyclecast.hub.telemetry.ConnectionState
import java.util.Locale

private const val NO_VALUE = "—"

/** A bare readout of the live numbers; the Ride Screen replaces it in M1. */
@Composable
fun LiveNumbersScreen(numbers: LiveNumbers, modifier: Modifier = Modifier) {
    Surface(modifier.fillMaxSize()) {
        Column(
            Modifier.padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                Readout("W", numbers.watts?.toString())
                Readout("RPM", numbers.cadenceRpm?.let { String.format(Locale.US, "%.1f", it) })
                Readout("Knob", numbers.resistance?.toString())
                Readout("HR", numbers.heartRateBpm?.toString())
            }
            Text(
                "Bike: ${numbers.bike.label()} · HR Strap: ${numbers.hrStrap.label()}",
                style = MaterialTheme.typography.bodyLarge,
            )
        }
    }
}

@Composable
private fun Readout(label: String, value: String?) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value ?: NO_VALUE, style = MaterialTheme.typography.displayLarge)
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

private fun ConnectionState.label() = when (this) {
    ConnectionState.Disconnected -> "not connected"
    ConnectionState.Connecting -> "connecting"
    ConnectionState.Connected -> "connected"
}

@Preview(widthDp = 800, heightDp = 360)
@Composable
private fun LiveNumbersScreenPreview() {
    MaterialTheme {
        LiveNumbersScreen(
            LiveNumbers(
                watts = 135, cadenceRpm = 88.5, resistance = 30, heartRateBpm = 124,
                bike = ConnectionState.Connected, hrStrap = ConnectionState.Connected,
            ),
        )
    }
}
