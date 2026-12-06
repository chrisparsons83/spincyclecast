package com.spincyclecast.hub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.spincyclecast.hub.telemetry.BikeStatus

/** Whether a ride can start with the bike in [this] state; null is a Sandbox source, which needs no bike. */
internal fun BikeStatus?.allowsStart(): Boolean = this?.readyToRide ?: true

/**
 * The one-time bike setup: turn off the console's Auto Connect HR, so pairing
 * the HR Strap to the console never knocks the bike out of standard mode.
 * Shown until the rider says it is done.
 */
@Composable
fun BikeSetupCard(onDone: () -> Unit, modifier: Modifier = Modifier) {
    Card(modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.bike_setup_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.bike_setup_auto_connect_hr), style = MaterialTheme.typography.bodyMedium)
            Button(onClick = onDone) { Text(stringResource(R.string.bike_setup_done)) }
        }
    }
}

/**
 * What the rider needs to know or do before the bike is ready: that it is
 * being looked for, the Bluetooth permission, proprietary-only mode, or that
 * it is connecting. Shows nothing once the bike is connected, or on a Sandbox
 * source.
 */
@Composable
fun BikeStatusCard(bike: BikeStatus?, onAllowBluetooth: () -> Unit, modifier: Modifier = Modifier) {
    if (bike.allowsStart()) return
    val problem = bike?.needsRider == true
    Card(
        modifier.fillMaxWidth(),
        colors = if (problem) {
            CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
        } else {
            CardDefaults.cardColors()
        },
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when (bike) {
                BikeStatus.Searching ->
                    Text(stringResource(R.string.bike_searching), style = MaterialTheme.typography.bodyMedium)
                BikeStatus.PermissionNeeded -> {
                    Text(stringResource(R.string.bike_permission_needed), style = MaterialTheme.typography.bodyMedium)
                    Button(onClick = onAllowBluetooth) { Text(stringResource(R.string.allow_bluetooth)) }
                }
                BikeStatus.BluetoothOff ->
                    Text(stringResource(R.string.bike_bluetooth_off), style = MaterialTheme.typography.bodyMedium)
                is BikeStatus.ProprietaryOnly -> {
                    Text(stringResource(R.string.bike_proprietary_only_title), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.bike_proprietary_only), style = MaterialTheme.typography.bodyMedium)
                }
                BikeStatus.Idle, is BikeStatus.Connecting, is BikeStatus.Connected, null ->
                    Text(stringResource(R.string.bike_connecting), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
