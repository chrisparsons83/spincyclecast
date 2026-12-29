package com.spincyclecast.hub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.spincyclecast.design.GlassButton
import com.spincyclecast.design.GradientButton
import com.spincyclecast.design.Palette
import com.spincyclecast.hub.queue.LoadStatus
import com.spincyclecast.hub.settings.DefaultLengths
import com.spincyclecast.hub.settings.FallbackChannel
import com.spincyclecast.hub.settings.HrBand
import com.spincyclecast.hub.settings.RememberedBike
import com.spincyclecast.hub.settings.RememberedStrap
import com.spincyclecast.hub.storage.SteadyWattsChange
import com.spincyclecast.hub.storage.SteadyWattsChangeReason
import com.spincyclecast.hub.workout.WORKOUT_LENGTHS_MINUTES
import com.spincyclecast.hub.youtube.Channel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Settings (portrait): Steady Watts with its change log and a manual edit, the
 * Endurance HR band, the default ride lengths, the Fallback Channel, the remembered bike and HR
 * Strap each with "Forget device", backup and restore, the YouTube sign-in, and
 * the build's version.
 */
@Composable
fun SettingsScreen(
    steadyWattsChanges: List<SteadyWattsChange>,
    hrBand: HrBand,
    defaultLengths: DefaultLengths,
    onEditSteadyWatts: (Int) -> Unit,
    onHrBandChange: (HrBand) -> Unit,
    onDefaultLengthsChange: (DefaultLengths) -> Unit,
    /** Null until checked. */
    youTubeSignedIn: Boolean?,
    onSignInToYouTube: () -> Unit,
    onBack: () -> Unit,
    /** This build's version name, in small text at the bottom. */
    version: String,
    modifier: Modifier = Modifier,
    /** The channel whose live stream ends every Ride Queue; null when none is chosen. */
    fallbackChannel: FallbackChannel? = null,
    /** The channels the rider subscribes to, to choose the Fallback Channel from; empty until YouTube answers. */
    subscriptions: List<Channel> = emptyList(),
    /** Where fetching them stands; says why when there are none to choose from. */
    subscriptionsStatus: LoadStatus = LoadStatus.NotLoaded,
    /** Fetches the channels unless they are in: called on opening Settings, and by Retry. */
    onLoadSubscriptions: () -> Unit = {},
    onFallbackChannelChange: (FallbackChannel?) -> Unit = {},
    /** The bike found on first use; null until found or once forgotten. */
    rememberedBike: RememberedBike? = null,
    onForgetBike: () -> Unit = {},
    /** The HR Strap found on first use; null until found or once forgotten. */
    rememberedStrap: RememberedStrap? = null,
    onForgetStrap: () -> Unit = {},
    /** Chooses where to save a backup zip; the backup is written there. */
    onExportBackup: () -> Unit = {},
    /** Chooses a backup zip to restore from; asked only after the rider confirms replacing everything. */
    onRestoreBackup: () -> Unit = {},
    /** The last backup or restore's result, or null. */
    backupMessage: String? = null,
    backupWorking: Boolean = false,
) {
    ScreenOrientation(Orientation.Portrait)
    LaunchedEffect(Unit) { onLoadSubscriptions() }
    var steadyWattsText by rememberSaveable { mutableStateOf("") }
    val newSteadyWatts = parseSteadyWatts(steadyWattsText)
    val current = steadyWattsChanges.firstOrNull()?.newWatts
    val lengths = WORKOUT_LENGTHS_MINUTES
    Surface(modifier.fillMaxSize(), color = Color.Transparent) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).windowInsetsPadding(ScreenBodyInsets).padding(PAGE_PADDING),
            verticalArrangement = Arrangement.spacedBy(CARD_GAP),
        ) {
            ScreenHeader(stringResource(R.string.settings), onBack = onBack)

            SectionCard(title = stringResource(R.string.steady_watts)) {
                Text(
                    current?.let { stringResource(R.string.steady_watts_value, it) } ?: NO_VALUE,
                    style = MaterialTheme.typography.headlineSmall,
                )
                SteadyWattsField(steadyWattsText, onChange = { steadyWattsText = it })
                GradientButton(
                    onClick = {
                        newSteadyWatts?.let(onEditSteadyWatts)
                        steadyWattsText = ""
                    },
                    enabled = newSteadyWatts != null && newSteadyWatts != current,
                ) {
                    Text(stringResource(R.string.change_steady_watts))
                }
                Text(
                    stringResource(R.string.steady_watts_changes),
                    style = MaterialTheme.typography.labelMedium,
                    color = Palette.TextSecondary,
                )
                for (change in steadyWattsChanges) SteadyWattsChangeRow(change)
            }

            SectionCard(title = stringResource(R.string.endurance_hr_band)) {
                Stepper(
                    label = stringResource(R.string.hr_band_low),
                    value = "${hrBand.lowBpm}",
                    onDecrease = { onHrBandChange(hrBand.copy(lowBpm = hrBand.lowBpm - 1)) },
                    onIncrease = { onHrBandChange(hrBand.copy(lowBpm = hrBand.lowBpm + 1)) },
                    canDecrease = hrBand.lowBpm > MIN_BPM,
                    canIncrease = hrBand.lowBpm < hrBand.highBpm - 1,
                )
                Stepper(
                    label = stringResource(R.string.hr_band_high),
                    value = "${hrBand.highBpm}",
                    onDecrease = { onHrBandChange(hrBand.copy(highBpm = hrBand.highBpm - 1)) },
                    onIncrease = { onHrBandChange(hrBand.copy(highBpm = hrBand.highBpm + 1)) },
                    canDecrease = hrBand.highBpm > hrBand.lowBpm + 1,
                    canIncrease = hrBand.highBpm < MAX_BPM,
                )
            }

            SectionCard(title = stringResource(R.string.default_ride_lengths)) {
                Stepper(
                    label = stringResource(R.string.family_endurance),
                    value = stringResource(R.string.minutes, defaultLengths.enduranceMinutes),
                    onDecrease = { onDefaultLengthsChange(defaultLengths.copy(enduranceMinutes = defaultLengths.enduranceMinutes - lengths.step)) },
                    onIncrease = { onDefaultLengthsChange(defaultLengths.copy(enduranceMinutes = defaultLengths.enduranceMinutes + lengths.step)) },
                    canDecrease = defaultLengths.enduranceMinutes > lengths.first,
                    canIncrease = defaultLengths.enduranceMinutes < lengths.last,
                )
                Stepper(
                    label = stringResource(R.string.other_families),
                    value = stringResource(R.string.minutes, defaultLengths.otherMinutes),
                    onDecrease = { onDefaultLengthsChange(defaultLengths.copy(otherMinutes = defaultLengths.otherMinutes - lengths.step)) },
                    onIncrease = { onDefaultLengthsChange(defaultLengths.copy(otherMinutes = defaultLengths.otherMinutes + lengths.step)) },
                    canDecrease = defaultLengths.otherMinutes > lengths.first,
                    canIncrease = defaultLengths.otherMinutes < lengths.last,
                )
            }

            SectionCard(title = stringResource(R.string.fallback_channel)) {
                FallbackChannelSetting(
                    chosen = fallbackChannel,
                    subscriptions = subscriptions,
                    status = subscriptionsStatus,
                    onSignIn = onSignInToYouTube,
                    onRetry = onLoadSubscriptions,
                    onChange = onFallbackChannelChange,
                )
            }

            SectionCard(title = stringResource(R.string.devices)) {
                RememberedDeviceRow(
                    device = rememberedBike?.let { stringResource(R.string.bike_remembered, it.name, it.address) },
                    none = stringResource(R.string.no_bike_remembered),
                    forgetDescription = stringResource(R.string.forget_bike_description),
                    onForget = onForgetBike,
                )
                RememberedDeviceRow(
                    device = rememberedStrap?.let { stringResource(R.string.strap_remembered, it.name, it.address) },
                    none = stringResource(R.string.no_strap_remembered),
                    forgetDescription = stringResource(R.string.forget_strap_description),
                    onForget = onForgetStrap,
                )
            }

            SectionCard(title = stringResource(R.string.backup)) {
                BackupSetting(onExportBackup, onRestoreBackup, backupMessage, backupWorking)
            }

            SectionCard(title = stringResource(R.string.youtube)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        when (youTubeSignedIn) {
                            true -> stringResource(R.string.youtube_signed_in)
                            false -> stringResource(R.string.youtube_signed_out)
                            null -> NO_VALUE
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    if (youTubeSignedIn == false) {
                        GradientButton(onClick = onSignInToYouTube) { Text(stringResource(R.string.youtube_sign_in)) }
                    }
                }
            }

            Text(
                stringResource(R.string.version, version),
                style = MaterialTheme.typography.bodySmall,
                color = Palette.TextSecondary,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        }
    }
}

/**
 * The remembered bike or HR Strap, as [device] says it, with Forget; or [none]
 * when there isn't one. TalkBack and tests tell the two Forgets apart by
 * [forgetDescription].
 */
@Composable
private fun RememberedDeviceRow(device: String?, none: String, forgetDescription: String, onForget: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(device ?: none, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        if (device != null) {
            LinkButton(
                stringResource(R.string.forget_device),
                onClick = onForget,
                modifier = Modifier.semantics { contentDescription = forgetDescription },
            )
        }
    }
}

/** Export a backup zip, or restore one after the rider has confirmed that it replaces everything. */
@Composable
private fun BackupSetting(
    onExport: () -> Unit,
    onRestore: () -> Unit,
    message: String?,
    working: Boolean,
) {
    var confirmingRestore by rememberSaveable { mutableStateOf(false) }
    Text(stringResource(R.string.backup_explained), style = MaterialTheme.typography.bodySmall, color = Palette.TextSecondary)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        GlassButton(onClick = onExport, enabled = !working) { Text(stringResource(R.string.backup_export)) }
        GlassButton(onClick = { confirmingRestore = true }, enabled = !working) {
            Text(stringResource(R.string.backup_restore))
        }
    }
    if (working) Text(stringResource(R.string.backup_working), style = MaterialTheme.typography.bodyMedium)
    message?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
    if (confirmingRestore) {
        ConfirmDialog(
            title = stringResource(R.string.backup_restore_question),
            safeLabel = stringResource(R.string.backup_restore_keep),
            destructiveLabel = stringResource(R.string.backup_restore_choose),
            onSafe = { confirmingRestore = false },
            onDestructive = {
                confirmingRestore = false
                onRestore()
            },
        )
    }
}

/**
 * The one Fallback Channel: shown with Clear once chosen, and chosen from the
 * channels the rider subscribes to, so its live stream can end every Ride Queue.
 * With none to choose from, it says why, as [status] has it.
 */
@Composable
private fun FallbackChannelSetting(
    chosen: FallbackChannel?,
    subscriptions: List<Channel>,
    status: LoadStatus,
    onSignIn: () -> Unit,
    onRetry: () -> Unit,
    onChange: (FallbackChannel?) -> Unit,
) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    Text(
        stringResource(R.string.fallback_channel_explained),
        style = MaterialTheme.typography.bodySmall,
        color = Palette.TextSecondary,
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            chosen?.title ?: stringResource(R.string.no_fallback_channel),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        if (chosen != null) {
            LinkButton(stringResource(R.string.clear), onClick = { onChange(null) })
        }
        LinkButton(stringResource(if (choosing) R.string.done else R.string.choose), onClick = { choosing = !choosing })
    }
    if (choosing) {
        if (subscriptions.isEmpty()) {
            LoadStatusRow(
                status,
                loadingText = stringResource(R.string.feed_refreshing),
                emptyText = stringResource(R.string.channels_empty),
                onSignIn = onSignIn,
                onRetry = onRetry,
                signInText = stringResource(R.string.fallback_channel_sign_in_needed),
            )
        }
        for (channel in subscriptions) {
            TextButton(
                onClick = {
                    onChange(FallbackChannel(channel.id, channel.title))
                    choosing = false
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.textButtonColors(contentColor = Palette.AccentText),
            ) {
                Text(channel.title, Modifier.weight(1f))
                if (channel.id == chosen?.id) Text(stringResource(R.string.chosen))
            }
        }
    }
}

@Composable
private fun SteadyWattsChangeRow(change: SteadyWattsChange) {
    val reason = stringResource(
        when (change.reason) {
            SteadyWattsChangeReason.Initial -> R.string.reason_initial
            SteadyWattsChangeReason.AcceptedSuggestion -> R.string.reason_accepted_suggestion
            SteadyWattsChangeReason.AcceptedGapCut -> R.string.reason_accepted_gap_cut
            SteadyWattsChangeReason.ManualEdit -> R.string.reason_manual_edit
        },
    )
    val values = change.oldWatts?.let { "$it → ${change.newWatts} W" } ?: "${change.newWatts} W"
    Row(Modifier.fillMaxWidth()) {
        Text(formatDate(change.changedAt), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text("$values · $reason", style = MaterialTheme.typography.bodyMedium)
    }
}

private fun formatDate(instant: Instant): String =
    DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US).withZone(ZoneId.systemDefault()).format(instant)

private const val MIN_BPM = 60
private const val MAX_BPM = 200

@Preview(widthDp = 360, heightDp = 900)
@Composable
private fun SettingsScreenPreview() {
    RideHubTheme {
        SettingsScreen(
            steadyWattsChanges = listOf(
                SteadyWattsChange(2, Instant.parse("2026-12-10T18:00:00Z"), 140, 145, SteadyWattsChangeReason.ManualEdit),
                SteadyWattsChange(1, Instant.parse("2026-12-03T18:00:00Z"), null, 140, SteadyWattsChangeReason.Initial),
            ),
            hrBand = HrBand.Default,
            defaultLengths = DefaultLengths(),
            onEditSteadyWatts = {},
            onHrBandChange = {},
            onDefaultLengthsChange = {},
            youTubeSignedIn = true,
            onSignInToYouTube = {},
            onBack = {},
            version = "0.1.151",
            rememberedBike = RememberedBike("C4:7F:51:00:12:34", "ICSE"),
        )
    }
}
