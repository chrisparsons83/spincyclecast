package com.spincyclecast.hub

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.spincyclecast.hub.queue.RidePlaylist
import com.spincyclecast.hub.ride.Change
import com.spincyclecast.hub.ride.Direction
import com.spincyclecast.hub.ride.KnobHint
import com.spincyclecast.hub.ride.LiveNumbers
import com.spincyclecast.hub.ride.SignalState
import com.spincyclecast.hub.ride.StepCue
import com.spincyclecast.hub.ride.StepReadout
import com.spincyclecast.hub.telemetry.ConnectionState
import com.spincyclecast.hub.tv.TvOverlay
import com.spincyclecast.hub.tv.TvStatus
import com.spincyclecast.hub.workout.CadenceBand
import com.spincyclecast.hub.workout.StepKind
import com.spincyclecast.hub.workout.WattBand
import com.spincyclecast.hub.workout.WorkoutStep
import com.spincyclecast.shared.OverlaySide
import com.spincyclecast.shared.PlaylistStatus
import java.util.Locale

/** The Ride Screen (landscape) for a ride being recorded. */
@Composable
fun RideScreen(
    riding: RideHubState.Riding,
    tvStatus: TvStatus,
    tvPlaylistStatus: PlaylistStatus?,
    overlay: TvOverlay,
    onDockOverlay: (OverlaySide) -> Unit,
    onToggleOverlay: () -> Unit,
    onSkipVideo: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onEndRide: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ride = riding.ride
    val playlist by riding.playlist.collectAsStateWithLifecycle()
    val numbers by ride.recorder.live.collectAsStateWithLifecycle()
    val secondsRidden by ride.recorder.secondsRidden.collectAsStateWithLifecycle()
    val paused by ride.recorder.paused.collectAsStateWithLifecycle()
    val signal by ride.recorder.signal.collectAsStateWithLifecycle()
    val cue by ride.cue.collectAsStateWithLifecycle()
    RideScreen(
        numbers, secondsRidden, paused, signal, ride.steps, cue, tvStatus, onPause, onResume, onEndRide, modifier,
        plannedLengthSeconds = ride.plannedLengthSeconds,
        tvPlaylistStatus = tvPlaylistStatus,
        playlist = playlist,
        overlay = overlay,
        onDockOverlay = onDockOverlay,
        onToggleOverlay = onToggleOverlay,
        onSkipVideo = onSkipVideo,
    )
}

/**
 * Large controls with the live numbers kept to one compact row, since the
 * rider watches the TV. Pause / Resume is the largest button, with a PAUSED chip
 * while paused. The row also shows the time left, and chips say which of the
 * bike, HR Strap and TV Companion are up. A full-width bar warns when the bike
 * or HR Strap is Signal Lost, and that device's numbers show no value with a
 * small red mark. A Workout adds a one-line step readout with its knob hint,
 * time in band and one cue. The TV chip also says whether it is playing the
 * Ride Queue, and a line says what became of the queue on its way to YouTube.
 * The overlay pad's arrows dock the Telemetry Overlay to their side and its
 * centre shows or hides it, greyed out while the TV lacks the overlay
 * permission. Skip video moves the TV on to the next video while it plays
 * the Ride Queue. Keeps the display on.
 */
@Composable
fun RideScreen(
    numbers: LiveNumbers,
    secondsRidden: Int,
    paused: Boolean,
    signal: SignalState,
    steps: List<WorkoutStep>,
    cue: StepCue?,
    tvStatus: TvStatus,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onEndRide: () -> Unit,
    modifier: Modifier = Modifier,
    /** How long the ride is meant to last; null for a Free Ride, which has no length. */
    plannedLengthSeconds: Int? = null,
    /** Whether the TV Companion has the ride's playlist playing; null when it hasn't said. */
    tvPlaylistStatus: PlaylistStatus? = null,
    /** Where writing the Ride Queue to YouTube has got to. */
    playlist: RidePlaylist = RidePlaylist.NoQueue(),
    /** Where the Telemetry Overlay is, for the overlay pad. */
    overlay: TvOverlay = TvOverlay(OverlaySide.Right, visible = true),
    onDockOverlay: (OverlaySide) -> Unit = {},
    onToggleOverlay: () -> Unit = {},
    /** Skips to the next video on the TV; enabled only while the TV is playing the Ride Queue. */
    onSkipVideo: () -> Unit = {},
) {
    ScreenOrientation(Orientation.Landscape)
    KeepScreenOn()
    var confirmingEnd by rememberSaveable { mutableStateOf(false) }
    Surface(modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            SignalBanner(signal)
            Column(
                Modifier.weight(1f).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // The chips have a row of their own, so the step readout gets the full width.
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                ) {
                    LinkChip(numbers.bike, R.string.bike_connected, R.string.bike_not_connected)
                    LinkChip(numbers.hrStrap, R.string.strap_connected, R.string.strap_not_connected)
                    TvChip(tvStatus, tvPlaylistStatus)
                }
                if (steps.isNotEmpty()) StepReadoutLine(cue)
                RideQueueNotice(playlist)
                if (overlay.permissionMissing) {
                    Text(
                        stringResource(R.string.tv_overlay_permission_missing),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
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
                    Readout(
                        stringResource(R.string.left),
                        plannedLengthSeconds?.let { formatDuration((it - secondsRidden).coerceAtLeast(0)) },
                    )
                    if (paused) PausedChip()
                }
                Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    OverlayPad(overlay, onDockOverlay, onToggleOverlay, Modifier.fillMaxHeight().width(280.dp))
                    Button(
                        onClick = if (paused) onResume else onPause,
                        modifier = Modifier.weight(2f).fillMaxHeight(),
                    ) {
                        Text(
                            stringResource(if (paused) R.string.resume else R.string.pause),
                            style = MaterialTheme.typography.displayMedium,
                        )
                    }
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        OutlinedButton(
                            onClick = onSkipVideo,
                            enabled = tvStatus == TvStatus.Connected && tvPlaylistStatus == PlaylistStatus.Opened,
                            modifier = Modifier.fillMaxWidth().weight(1f),
                        ) {
                            Text(stringResource(R.string.skip_video), style = MaterialTheme.typography.headlineSmall)
                        }
                        OutlinedButton(onClick = { confirmingEnd = true }, modifier = Modifier.fillMaxWidth().weight(1f)) {
                            Text(stringResource(R.string.end_ride), style = MaterialTheme.typography.headlineMedium)
                        }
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
    val message = signalBannerText(signal, LocalContext.current.resources) ?: return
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

/**
 * The step being ridden, its watt band, the knob hint once the Samples support
 * one, and the time left; then its time in band and the one cue to act on.
 * Once the steps are done, says so.
 */
@Composable
private fun StepReadoutLine(cue: StepCue?) {
    if (cue == null) {
        Text(
            stringResource(R.string.workout_complete),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )
        return
    }
    val readout = cue.readout
    val hint = cue.knobHint
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            if (hint == null) {
                stringResource(
                    R.string.step_readout,
                    stepName(readout.kind),
                    formatWattBand(readout.watts),
                    formatDuration(readout.secondsLeft),
                )
            } else {
                stringResource(
                    R.string.step_readout_with_knob,
                    stepName(readout.kind),
                    formatWattBand(readout.watts),
                    hint.knob,
                    hint.cadenceRpm,
                    formatDuration(readout.secondsLeft),
                )
            },
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(
                stringResource(R.string.cue_in_band, formatDuration(cue.secondsInBand)),
                style = MaterialTheme.typography.titleMedium,
            )
            cue.change?.let { change ->
                Text(changeText(change), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
        }
    }
}

/** The one thing to change now, in the rider's words. */
@Composable
private fun changeText(change: Change): String = when (change) {
    is Change.Cadence -> stringResource(
        if (change.direction == Direction.Up) R.string.cue_spin_up else R.string.cue_spin_down,
        change.targetRpm,
    )
    is Change.Knob -> stringResource(
        if (change.direction == Direction.Up) R.string.cue_knob_up else R.string.cue_knob_down,
        change.target,
    )
    is Change.HeartRate -> {
        val knob = change.knobSteps
        when {
            change.direction == Direction.Up && knob != null -> stringResource(R.string.cue_hr_push_knob, change.wattsDelta, knob)
            change.direction == Direction.Up -> stringResource(R.string.cue_hr_push_watts, change.wattsDelta)
            knob != null -> stringResource(R.string.cue_hr_ease_off_knob, change.wattsDelta, knob)
            else -> stringResource(R.string.cue_hr_ease_off_watts, change.wattsDelta)
        }
    }
}

/** What became of the Ride Queue on its way to YouTube, when there is anything to tell. */
@Composable
private fun RideQueueNotice(playlist: RidePlaylist) {
    val lines = buildList {
        if (playlist.dropped.isNotEmpty()) {
            val count = playlist.dropped.size
            add(
                pluralStringResource(
                    R.plurals.ride_queue_dropped, count, count, playlist.dropped.joinToString(", ") { it.title },
                ),
            )
        }
        if (playlist is RidePlaylist.Failed) add(stringResource(R.string.ride_queue_not_saved))
    }
    if (lines.isEmpty()) return
    Column {
        lines.forEach { line ->
            Text(line, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.error)
        }
    }
}

/** One link's chip, so the rider can see at a glance which of the bike and HR Strap are up. */
@Composable
private fun LinkChip(state: ConnectionState, connectedLabel: Int, notConnectedLabel: Int) {
    val connected = state == ConnectionState.Connected
    Surface(
        color = if (connected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant,
        contentColor = if (connected) {
            MaterialTheme.colorScheme.onSecondaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        shape = MaterialTheme.shapes.small,
    ) {
        Text(
            stringResource(if (connected) connectedLabel else notConnectedLabel),
            Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            style = MaterialTheme.typography.titleMedium,
        )
    }
}

/** Whether the ride is reaching the TV Companion, and playing the Ride Queue there; the ride never waits for it. */
@Composable
private fun TvChip(status: TvStatus, playlist: PlaylistStatus?) {
    val playlistFailed = status == TvStatus.Connected && playlist == PlaylistStatus.Failed
    val problem = status == TvStatus.UpdateNeeded || playlistFailed
    Surface(
        color = if (problem) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
        contentColor = if (problem) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer,
        shape = MaterialTheme.shapes.small,
    ) {
        Text(
            stringResource(
                when (status) {
                    TvStatus.NotFound -> R.string.tv_not_found
                    TvStatus.Connected -> when (playlist) {
                        PlaylistStatus.Opened -> R.string.tv_playing_queue
                        PlaylistStatus.Failed -> R.string.tv_queue_failed
                        PlaylistStatus.None, null -> R.string.tv_connected
                    }
                    TvStatus.UpdateNeeded -> R.string.tv_update_needed
                },
            ),
            Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            style = MaterialTheme.typography.titleMedium,
        )
    }
}

/**
 * Four arrows that dock the Telemetry Overlay to their side, the one it is on
 * marked, around a centre button that shows or hides it.
 */
@Composable
private fun OverlayPad(
    overlay: TvOverlay,
    onDock: (OverlaySide) -> Unit,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    @Composable
    fun Arrow(side: OverlaySide, modifier: Modifier) {
        val selected = overlay.side == side
        val (arrow, descriptionRes) = when (side) {
            OverlaySide.Left -> "◀" to R.string.dock_overlay_left
            OverlaySide.Right -> "▶" to R.string.dock_overlay_right
            OverlaySide.Top -> "▲" to R.string.dock_overlay_top
            OverlaySide.Bottom -> "▼" to R.string.dock_overlay_bottom
        }
        val description = stringResource(descriptionRes)
        val colors = if (selected) ButtonDefaults.buttonColors() else ButtonDefaults.filledTonalButtonColors()
        Button(
            onClick = { onDock(side) },
            colors = colors,
            contentPadding = PaddingValues(0.dp),
            modifier = modifier.semantics {
                contentDescription = description
                this.selected = selected
            },
        ) {
            Text(arrow, style = MaterialTheme.typography.headlineMedium)
        }
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val cell = Modifier.fillMaxHeight()
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.Center) {
            Arrow(OverlaySide.Top, cell.width(88.dp))
        }
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Arrow(OverlaySide.Left, cell.width(64.dp))
            OutlinedButton(
                onClick = onToggle,
                enabled = !overlay.permissionMissing,
                contentPadding = PaddingValues(horizontal = 4.dp),
                modifier = cell.weight(1f),
            ) {
                Text(
                    stringResource(if (overlay.visible) R.string.hide_overlay else R.string.show_overlay),
                    style = MaterialTheme.typography.titleSmall,
                    textAlign = TextAlign.Center,
                )
            }
            Arrow(OverlaySide.Right, cell.width(64.dp))
        }
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.Center) {
            Arrow(OverlaySide.Bottom, cell.width(88.dp))
        }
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
            cue = StepCue(
                StepReadout(StepKind.EnduranceBlock, WattBand(133, 147), secondsLeft = 1200),
                KnobHint(knob = 38, cadenceRpm = 85),
                secondsInBand = 240,
                change = Change.Knob(Direction.Up, 38),
            ),
            tvStatus = TvStatus.Connected,
            onPause = {},
            onResume = {},
            onEndRide = {},
        )
    }
}
