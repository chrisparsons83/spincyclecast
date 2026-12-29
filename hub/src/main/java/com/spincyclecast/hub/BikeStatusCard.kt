package com.spincyclecast.hub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.spincyclecast.design.GlassCard
import com.spincyclecast.design.GradientButton
import com.spincyclecast.design.Palette
import com.spincyclecast.hub.debug.TelemetrySourceChoice
import com.spincyclecast.hub.telemetry.BikeStatus
import com.spincyclecast.hub.telemetry.StrapStatus

/** Whether a ride can start with the bike in [this] state; null is a Sandbox source, which needs no bike. */
internal fun BikeStatus?.allowsStart(): Boolean = this?.readyToRide ?: true

/**
 * The one-time bike setup: turn off the console's Auto Connect HR, so pairing
 * the HR Strap to the console never knocks the bike out of standard mode.
 * Shown until the rider says it is done.
 */
@Composable
fun BikeSetupCard(onDone: () -> Unit, modifier: Modifier = Modifier) {
    GlassCard(modifier.fillMaxWidth()) {
        Column(Modifier.padding(CARD_PADDING), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.bike_setup_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.bike_setup_auto_connect_hr), style = MaterialTheme.typography.bodyMedium, color = Palette.TextSecondary)
            GradientButton(onClick = onDone) { Text(stringResource(R.string.bike_setup_done)) }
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
    val content: @Composable ColumnScope.() -> Unit = {
        Column(Modifier.padding(CARD_PADDING), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            when (bike) {
                BikeStatus.Searching ->
                    Text(stringResource(R.string.bike_searching), style = MaterialTheme.typography.bodyMedium)
                BikeStatus.PermissionNeeded -> {
                    Text(stringResource(R.string.bike_permission_needed), style = MaterialTheme.typography.bodyMedium)
                    GradientButton(onClick = onAllowBluetooth) { Text(stringResource(R.string.allow_bluetooth)) }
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
    // A problem the rider must fix stays a solid red card, so it can't be mistaken for an ordinary one.
    if (problem) {
        AlertCard(modifier, content)
    } else {
        GlassCard(modifier.fillMaxWidth(), content = content)
    }
}

/** A solid red card, for what the rider must not mistake for an ordinary card. */
@Composable
private fun AlertCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        content = content,
    )
}

/**
 * On a Sandbox source, stands where the bike's status would and says the
 * numbers aren't the rider's: a solid card, so it can't be missed. Its button
 * chooses the real source, and can't be tapped while [switching]. Shows nothing
 * on the real source, and never stops a ride from starting.
 */
@Composable
fun SandboxSourceCard(
    source: TelemetrySourceChoice,
    switching: Boolean,
    onUseRealBike: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val warning = source.sandboxFlag?.warning ?: return
    AlertCard(modifier) {
        Column(Modifier.padding(CARD_PADDING), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(warning), style = MaterialTheme.typography.titleMedium)
            GradientButton(onClick = onUseRealBike, enabled = !switching) { Text(stringResource(R.string.use_the_real_bike)) }
        }
    }
}

/**
 * Where the optional HR Strap stands: connected (with its battery level once
 * known), being looked for, not found so far, or not available, in which case
 * heart rate shows "—" and is recorded empty. Never gates the start of a ride.
 */
@Composable
fun StrapStatusChip(strap: StrapStatus) {
    val (label, state) = when (strap) {
        is StrapStatus.Connected -> {
            val battery = strap.batteryPercent
            val label = if (battery == null) {
                stringResource(R.string.strap_connected)
            } else {
                stringResource(R.string.strap_connected_battery, battery)
            }
            label to ChipState.Connected
        }
        StrapStatus.Searching, StrapStatus.Idle -> stringResource(R.string.strap_searching) to ChipState.Connecting
        is StrapStatus.Connecting -> stringResource(R.string.strap_connecting) to ChipState.Connecting
        is StrapStatus.NotFound -> stringResource(R.string.strap_not_found) to ChipState.Alert
        StrapStatus.PermissionNeeded, StrapStatus.BluetoothOff -> stringResource(R.string.strap_unavailable) to ChipState.Alert
    }
    StatusChip(label, state)
}
