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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
import com.spincyclecast.design.GlassButton
import com.spincyclecast.design.GlassCard
import com.spincyclecast.design.GradientButton
import com.spincyclecast.design.Palette
import com.spincyclecast.design.RideHubType
import com.spincyclecast.design.withTabularFigures
import com.spincyclecast.hub.debug.TelemetrySourceChoice
import com.spincyclecast.hub.queue.PlaylistFailure
import com.spincyclecast.hub.queue.QueuedVideo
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
    onTryPlaylistAgain: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onEndRide: () -> Unit,
    /** The chosen Telemetry Source, which a ride can't outlive: it only changes between rides. */
    source: TelemetrySourceChoice,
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
        onTryPlaylistAgain = onTryPlaylistAgain,
        overlay = overlay,
        onDockOverlay = onDockOverlay,
        onToggleOverlay = onToggleOverlay,
        onSkipVideo = onSkipVideo,
        source = source,
    )
}

/**
 * Large controls with the live numbers kept to one compact row, since the
 * rider watches the TV. The overlay pad is the largest control; Pause / Resume
 * is one of the big buttons, with a PAUSED chip while paused. The row also
 * shows the time left, and chips say which of the bike, HR Strap and TV
 * Companion are up. A full-width bar warns when the bike
 * or HR Strap is Signal Lost; that device's chip says so, and its numbers show
 * no value with a small red mark. A Workout adds a one-line step readout with its Cadence Band
 * or knob hint, time in band and one cue. The TV chip also says whether it is playing the
 * Ride Queue, and a line says what became of the queue on its way to YouTube.
 * The overlay pad's arrows dock the Telemetry Overlay to their side and its
 * centre shows or hides it, greyed out while the TV lacks the overlay
 * permission. Skip video moves the TV on to the next video while it plays
 * the Ride Queue. On a Sandbox source a chip says so for the whole ride.
 * Keeps the display on.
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
    /** Writes the Ride Queue to YouTube again, offered once writing it has failed. */
    onTryPlaylistAgain: () -> Unit = {},
    /** Where the Telemetry Overlay is, for the overlay pad. */
    overlay: TvOverlay = TvOverlay(OverlaySide.Right, visible = true),
    onDockOverlay: (OverlaySide) -> Unit = {},
    onToggleOverlay: () -> Unit = {},
    /** Skips to the next video on the TV; enabled only while the TV is playing the Ride Queue. */
    onSkipVideo: () -> Unit = {},
    /** The chosen Telemetry Source; a Sandbox one is named on a chip. */
    source: TelemetrySourceChoice = TelemetrySourceChoice.Real,
) {
    ScreenOrientation(Orientation.Landscape)
    KeepScreenOn()
    var confirmingEnd by rememberSaveable { mutableStateOf(false) }
    Surface(modifier.fillMaxSize(), color = Color.Transparent) {
        // Turned either way, the cutout and bars can fall on any side.
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            SignalBanner(signal)
            Column(
                Modifier.weight(1f).padding(PAGE_PADDING),
                verticalArrangement = Arrangement.spacedBy(CARD_GAP),
            ) {
                // The chips have the header's row to themselves, so the step readout gets the full width.
                ScreenHeader(
                    title = null,
                    modifier = Modifier.fillMaxWidth(),
                    inTitlePlace = {
                        if (playlist is RidePlaylist.Failed) RideQueueFailure(playlist.reason, onTryPlaylistAgain)
                    },
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SandboxSourceChip(source)
                        ConnectionChip(
                            numbers.bike,
                            signal.bikeLost,
                            R.string.bike_connected,
                            R.string.bike_not_connected,
                            R.string.signal_lost_bike,
                        )
                        ConnectionChip(
                            numbers.hrStrap,
                            signal.hrStrapLost,
                            R.string.strap_connected,
                            R.string.strap_not_connected,
                            R.string.signal_lost_hr,
                        )
                        TvChip(tvStatus, tvPlaylistStatus)
                    }
                }
                if (steps.isNotEmpty()) {
                    GlassCard(Modifier.fillMaxWidth()) {
                        Box(Modifier.padding(horizontal = CARD_PADDING, vertical = STRIP_PADDING)) { StepReadoutLine(cue) }
                    }
                }
                RideQueueNotice(playlist)
                if (overlay.permissionMissing) {
                    Text(
                        stringResource(R.string.tv_overlay_permission_missing),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Palette.LostText,
                    )
                }
                GlassCard(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = STRIP_PADDING),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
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
                }
                Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    OverlayPad(overlay, onDockOverlay, onToggleOverlay, Modifier.fillMaxHeight().width(OVERLAY_PAD_WIDTH))
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            GradientButton(
                                onClick = if (paused) onResume else onPause,
                                contentPadding = SHRINKING_PADDING,
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            ) {
                                Text(
                                    stringResource(if (paused) R.string.resume else R.string.pause),
                                    style = RideHubType.BigButtonLabel,
                                )
                            }
                            GlassButton(
                                onClick = onSkipVideo,
                                enabled = tvStatus == TvStatus.Connected && tvPlaylistStatus == PlaylistStatus.Opened,
                                contentPadding = SHRINKING_PADDING,
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            ) {
                                Text(stringResource(R.string.skip_video), style = RideHubType.BigButtonLabel)
                            }
                        }
                        GlassButton(
                            onClick = { confirmingEnd = true },
                            contentPadding = SHRINKING_PADDING,
                            modifier = Modifier.fillMaxWidth().weight(1f),
                        ) {
                            Text(stringResource(R.string.end_ride), style = RideHubType.BigButtonLabel)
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
        color = if (lost) Palette.Lost else Palette.BandIn,
        contentColor = Palette.Base,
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
 * The step being ridden, its watt band, a matched step's Cadence Band or
 * another's knob hint once the Samples support one, and the time left; then its
 * time in band and the one cue to act on. Once the steps are done, says so.
 */
@Composable
private fun StepReadoutLine(cue: StepCue?) {
    if (cue == null) {
        Text(stringResource(R.string.workout_complete), style = MaterialTheme.typography.titleMedium)
        return
    }
    val readout = cue.readout
    val hint = cue.knobHint
    val cadenceBand = cue.cadenceBand
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            if (cadenceBand != null) {
                stringResource(
                    R.string.step_readout_with_cadence,
                    stepName(readout.kind),
                    formatWattBand(readout.watts),
                    cadenceBand.lowRpm,
                    cadenceBand.highRpm,
                    formatDuration(readout.secondsLeft),
                )
            } else if (hint == null) {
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
            style = MaterialTheme.typography.titleMedium.withTabularFigures(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(
                stringResource(R.string.cue_in_band, formatDuration(cue.secondsInBand)),
                style = MaterialTheme.typography.bodyMedium.withTabularFigures(),
                color = Palette.TextSecondary,
            )
            cue.change?.let { change ->
                Text(changeText(change), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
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

/**
 * The videos of the Ride Queue that didn't make it to YouTube, when there are
 * any. A long list scrolls, to leave the height to the controls.
 */
@Composable
private fun RideQueueNotice(playlist: RidePlaylist) {
    val lines = buildList {
        if (playlist.dropped.isNotEmpty()) add(videosLine(R.plurals.ride_queue_dropped, playlist.dropped))
        if (playlist.notAdded.isNotEmpty()) add(videosLine(R.plurals.ride_queue_not_added, playlist.notAdded))
    }
    if (lines.isEmpty()) return
    Column(Modifier.heightIn(max = NOTICE_HEIGHT).verticalScroll(rememberScrollState())) {
        lines.forEach { line ->
            Text(line, style = MaterialTheme.typography.bodyMedium, color = Palette.LostText)
        }
    }
}

/**
 * Why writing the Ride Queue failed, beside a button to try it again. It sits
 * in the header, level with the chips, to leave the height to the controls.
 */
@Composable
private fun RideQueueFailure(failure: PlaylistFailure, onTryAgain: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            failureMessage(failure),
            Modifier.weight(1f, fill = false),
            style = MaterialTheme.typography.bodyMedium,
            color = Palette.LostText,
        )
        GlassButton(onClick = onTryAgain) {
            Text(stringResource(R.string.try_again), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** A line naming [videos], counted by [line]. */
@Composable
private fun videosLine(line: Int, videos: List<QueuedVideo>): String =
    pluralStringResource(line, videos.size, videos.size, videos.joinToString(", ") { it.title })

/** Why the Ride Queue couldn't be written, in the rider's words. */
@Composable
private fun failureMessage(failure: PlaylistFailure): String = when (failure) {
    PlaylistFailure.SignInNeeded -> stringResource(R.string.ride_queue_sign_in_needed)
    PlaylistFailure.QuotaUsedUp -> stringResource(R.string.ride_queue_quota_used_up)
    PlaylistFailure.Unreachable -> stringResource(R.string.ride_queue_unreachable)
    is PlaylistFailure.Refused -> stringResource(R.string.ride_queue_refused, failure.status)
}

/** No padding above or below, so a button the notices have squeezed keeps its label whole. */
private val SHRINKING_PADDING = PaddingValues(horizontal = 16.dp)

/** The overlay pad is the Ride Screen's largest control: its arrows are the ones the rider moves the numbers with. */
private val OVERLAY_PAD_WIDTH = 360.dp

/** Each of the pad's four arrows is this wide, so each is easy to hit. */
private val ARROW_WIDTH = 96.dp

/** The most height the videos named take: a line and the top of the next, which shows there is more. */
private val NOTICE_HEIGHT = 28.dp

/** Above and below the text on the Ride Screen's cards: tighter than [CARD_PADDING], to leave the height to the buttons. */
private val STRIP_PADDING = 10.dp

/** Whether the bike or the HR Strap is up; one in Signal Lost isn't, even while still connected. */
@Composable
private fun ConnectionChip(
    state: ConnectionState,
    lost: Boolean,
    connectedLabel: Int,
    notConnectedLabel: Int,
    lostLabel: Int,
) {
    val (label, chipState) = when {
        lost -> lostLabel to ChipState.Alert
        state == ConnectionState.Connected -> connectedLabel to ChipState.Connected
        else -> notConnectedLabel to ChipState.Connecting
    }
    StatusChip(stringResource(label), chipState)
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
        GlassButton(
            onClick = { onDock(side) },
            selected = selected,
            contentPadding = PaddingValues(0.dp),
            modifier = modifier.semantics {
                contentDescription = description
                this.selected = selected
            },
        ) {
            Text(arrow, style = RideHubType.ArrowLabel)
        }
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val cell = Modifier.fillMaxHeight()
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.Center) {
            Arrow(OverlaySide.Top, cell.width(ARROW_WIDTH))
        }
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Arrow(OverlaySide.Left, cell.width(ARROW_WIDTH))
            GlassButton(
                onClick = onToggle,
                enabled = !overlay.permissionMissing,
                contentPadding = PaddingValues(horizontal = 4.dp),
                modifier = cell.weight(1f),
            ) {
                Text(
                    stringResource(if (overlay.visible) R.string.hide_overlay else R.string.show_overlay),
                    style = RideHubType.BigButtonLabel,
                    textAlign = TextAlign.Center,
                )
            }
            Arrow(OverlaySide.Right, cell.width(ARROW_WIDTH))
        }
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.Center) {
            Arrow(OverlaySide.Bottom, cell.width(ARROW_WIDTH))
        }
    }
}

@Composable
private fun PausedChip() {
    StatusChip(stringResource(R.string.paused), ChipState.Alert, FontWeight.Bold)
}

@Composable
private fun Readout(label: String, value: String?, lost: Boolean = false) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(value ?: NO_VALUE, style = RideHubType.LiveNumbers)
            if (lost) {
                Box(
                    Modifier
                        .padding(start = 4.dp)
                        .size(8.dp)
                        .background(Palette.Lost, CircleShape),
                )
            }
        }
        Text(label, style = MaterialTheme.typography.labelMedium, color = Palette.TextSecondary)
    }
}

@Preview(widthDp = 800, heightDp = 360)
@Composable
private fun RideScreenPreview() {
    RideHubTheme {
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
