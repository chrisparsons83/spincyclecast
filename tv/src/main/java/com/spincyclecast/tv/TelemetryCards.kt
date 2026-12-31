package com.spincyclecast.tv

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spincyclecast.design.Palette
import com.spincyclecast.design.intensityColor
import com.spincyclecast.design.tvGlass
import com.spincyclecast.shared.CurrentStep
import com.spincyclecast.shared.Fit
import com.spincyclecast.shared.HubMessage
import com.spincyclecast.shared.NextStep
import com.spincyclecast.shared.OverlaySide
import com.spincyclecast.shared.OverlayStep
import com.spincyclecast.shared.RpmRange
import com.spincyclecast.shared.WattRange
import java.util.Locale

/**
 * The Telemetry Overlay's Step, Watts, Bike and Body cards, drawn from
 * exactly what [overlay]'s frame carries: stacked in a strip on the left or
 * right, side by side in a band on the top or bottom, where the Step card's
 * profile squashes into a thin bar. Each card is glass over the video, which
 * shows untouched between them. Sized to read from the couch. A source in
 * Signal Lost shows no value with a small red mark, and a paused ride says so.
 * While [TelemetryOverlay.Showing.disconnected], what's on the cards dims
 * behind a note that the phone is disconnected.
 */
@Composable
fun TelemetryCards(overlay: TelemetryOverlay.Showing, modifier: Modifier = Modifier) {
    val frame = overlay.frame
    val strip = overlay.side.isStrip
    val spacing = Arrangement.spacedBy(CARD_GAP)
    Box(modifier.fillMaxSize().padding(cardsPadding(overlay.side))) {
        CompositionLocalProvider(LocalContentAlpha provides if (overlay.disconnected) DIMMED else 1f) {
            if (strip) {
                // The Step card takes the height the others leave.
                Column(Modifier.fillMaxSize(), verticalArrangement = spacing) {
                    val card = Modifier.fillMaxWidth()
                    StepCard(frame, overlay.steps, strip, card.weight(1f))
                    WattsCard(frame, strip, card)
                    BikeCard(frame, strip, card)
                    BodyCard(frame, strip, card)
                }
            } else {
                Row(Modifier.fillMaxSize(), horizontalArrangement = spacing) {
                    val card = Modifier.fillMaxHeight()
                    // Wide enough for the next step on one line.
                    StepCard(frame, overlay.steps, strip, card.weight(1.6f))
                    WattsCard(frame, strip, card.weight(1f))
                    BikeCard(frame, strip, card.weight(1f))
                    BodyCard(frame, strip, card.weight(1f))
                }
            }
        }
        if (overlay.disconnected) {
            Text(
                stringResource(R.string.phone_disconnected),
                Modifier.align(Alignment.Center).tvGlass().padding(12.dp),
                color = Palette.TextPrimary,
                style = OverlayText,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/**
 * Time left in the step large, highlighted in its last 10 s, with the step's
 * name and band, the mini profile with a you-are-here marker, the next step
 * and elapsed/remaining. A Free Ride, or a Workout whose steps are done,
 * makes elapsed the big number, with any time left small below: the two are
 * too wide to be big on one line. A strip splits the step's and the next
 * step's lines in two; a band says Paused beside the big number, having no
 * height to spare. The profile takes what height the lines leave.
 */
@Composable
private fun StepCard(frame: HubMessage.OverlayFrame, steps: List<OverlayStep>, strip: Boolean, modifier: Modifier) {
    val step = frame.step
    Card(strip, modifier) {
        val big: @Composable () -> Unit = {
            if (step != null) {
                Big(formatClock(step.secondsLeft), color = if (step.secondsLeft <= LAST_SECONDS) Palette.Highlight else Palette.TextPrimary)
            } else {
                Big(formatClock(frame.elapsedSeconds))
            }
        }
        if (strip) {
            if (frame.paused) Paused()
            big()
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                big()
                if (frame.paused) Paused()
            }
        }
        if (step != null) {
            SplitInStrip(step.name, formatBand(step.watts), strip, bold = true)
        } else if (steps.isNotEmpty()) {
            Small(stringResource(R.string.workout_complete), bold = true)
        }
        if (steps.isNotEmpty()) {
            MiniProfile(
                steps,
                frame.elapsedSeconds,
                Modifier.fillMaxWidth()
                    .weight(1f, fill = false)
                    .heightIn(min = PROFILE_MIN, max = PROFILE_MAX)
                    .fillMaxHeight()
                    .testTag(MINI_PROFILE)
                    .padding(vertical = 2.dp),
            )
        }
        frame.nextStep?.let {
            SplitInStrip(
                stringResource(R.string.next_step, it.name),
                stringResource(R.string.dot_joined, formatBand(it.watts), formatClock(it.lengthSeconds)),
                strip,
            )
        }
        frame.remainingSeconds?.let {
            val left = stringResource(R.string.time_left, formatClock(it))
            Small(if (step != null) stringResource(R.string.dot_joined, formatClock(frame.elapsedSeconds), left) else left)
        }
    }
}

@Composable
private fun Paused() = Line(stringResource(R.string.paused), 24.sp, Palette.Highlight, bold = true)

/**
 * A step's name and its numbers: two small lines in a strip, which is too
 * narrow for them on one; joined by a dot in a band. The numbers keep their
 * tabular figures either way.
 */
@Composable
private fun SplitInStrip(name: String, numbers: String, strip: Boolean, bold: Boolean = false) {
    if (strip) {
        Small(name, bold, OverlayWords)
        Small(numbers, bold)
    } else {
        val joined = stringResource(R.string.dot_joined, name, numbers)
        val tabular = AnnotatedString.Range(TabularFigures, joined.length - numbers.length, joined.length)
        Small(AnnotatedString(joined, listOf(tabular)), bold, OverlayWords)
    }
}

/** Current watts large, coloured under/in/over its band, with the band and the ride average. */
@Composable
private fun WattsCard(frame: HubMessage.OverlayFrame, strip: Boolean, modifier: Modifier) {
    Card(strip, modifier) {
        Row(verticalAlignment = Alignment.Bottom) {
            Big(frame.watts?.toString() ?: NO_VALUE, color = fitColor(frame.wattsFit))
            if (frame.bikeLost) LostMark()
            Small(stringResource(R.string.unit_watts))
        }
        frame.step?.let { Small(formatBand(it.watts), bold = true) }
        Small(stringResource(R.string.average_watts, frame.averageWatts?.toString() ?: NO_VALUE))
    }
}

/**
 * Knob with this step's hinted knob, cadence with its Cadence Band or else its
 * hinted rpm, each coloured in/out. A strip puts each hint under its value, so
 * a Signal Lost mark can't push it out; a band puts it beside, all but a
 * Cadence Band, which is too wide for that.
 */
@Composable
private fun BikeCard(frame: HubMessage.OverlayFrame, strip: Boolean, modifier: Modifier) {
    Card(strip, modifier) {
        BikeValue(
            stringResource(R.string.knob, frame.knob?.toString() ?: NO_VALUE),
            fitColor(frame.knobFit),
            frame.bikeLost,
            frame.knobHint?.let { stringResource(R.string.knob_hint, it) },
            hintBelow = strip,
        )
        BikeValue(
            stringResource(R.string.cadence, frame.cadenceRpm?.toString() ?: NO_VALUE),
            fitColor(frame.cadenceFit),
            frame.bikeLost,
            frame.cadenceRange?.let { stringResource(R.string.cadence_range, it.low, it.high) }
                ?: frame.cadenceHintRpm?.let { stringResource(R.string.cadence_hint, it) },
            hintBelow = strip || frame.cadenceRange != null,
        )
    }
}

@Composable
private fun BikeValue(value: String, color: Color, lost: Boolean, hint: String?, hintBelow: Boolean) {
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Medium(value, color)
        if (lost) LostMark()
        if (!hintBelow) hint?.let { Small(it) }
    }
    if (hintBelow) hint?.let { Small(it) }
}

/** HR large, coloured against the Endurance HR band on Endurance rides, and kcal so far. */
@Composable
private fun BodyCard(frame: HubMessage.OverlayFrame, strip: Boolean, modifier: Modifier) {
    Card(strip, modifier) {
        Row(verticalAlignment = Alignment.Bottom) {
            Big(frame.heartRateBpm?.toString() ?: NO_VALUE, color = fitColor(frame.heartRateFit))
            if (frame.heartRateLost) LostMark()
            Small(stringResource(R.string.unit_bpm))
        }
        Small(stringResource(R.string.kcal, frame.kcal.toString()))
    }
}

/** The Workout's steps as blocks as wide as they are long and as tall as their target, with a marker at [elapsedSeconds]. */
@Composable
private fun MiniProfile(steps: List<OverlayStep>, elapsedSeconds: Int, modifier: Modifier) {
    val total = steps.last().endSecond
    val tallest = steps.maxOf { it.watts.low + it.watts.high }
    Canvas(modifier) {
        for (step in steps) {
            val left = size.width * step.startSecond / total
            val width = size.width * (step.endSecond - step.startSecond) / total
            val height = size.height * (step.watts.low + step.watts.high) / tallest
            drawRect(
                color = Color(step.colorArgb),
                topLeft = Offset(left, size.height - height),
                size = Size((width - 1f).coerceAtLeast(1f), height),
            )
        }
        val marker = size.width * elapsedSeconds.coerceAtMost(total) / total
        val markerWidth = 3.dp.toPx()
        drawRect(Palette.TextPrimary, topLeft = Offset(marker - markerWidth / 2, 0f), size = Size(markerWidth, size.height))
    }
}

@Composable
private fun Card(strip: Boolean, modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    // Every card is short of width, and a band's Step card of height.
    // The alpha goes inside the glass: over bright video a faded card leaves its numbers unreadable.
    Column(
        modifier.testTag(CARD).tvGlass().alpha(LocalContentAlpha.current).padding(horizontal = 8.dp, vertical = if (strip) 3.dp else 1.dp),
        verticalArrangement = Arrangement.Center,
        content = content,
    )
}

/** The small red mark beside a number whose source is in Signal Lost. */
@Composable
private fun LostMark() {
    Box(Modifier.padding(horizontal = 6.dp, vertical = 10.dp).size(10.dp).background(Palette.Lost, CircleShape))
}

@Composable
private fun Big(text: String, color: Color = Palette.TextPrimary) = Line(text, 39.sp, color, bold = true)

@Composable
private fun Medium(text: String, color: Color = Palette.TextPrimary) = Line(text, 28.sp, color, bold = true)

@Composable
private fun Small(text: String, bold: Boolean = false, style: TextStyle = OverlayText) =
    Small(AnnotatedString(text), bold, style)

@Composable
private fun Small(text: AnnotatedString, bold: Boolean, style: TextStyle) =
    Line(text, 16.sp, Palette.TextSecondary, bold, style)

@Composable
private fun Line(text: String, size: TextUnit, color: Color, bold: Boolean) =
    Line(AnnotatedString(text), size, color, bold, OverlayText)

@Composable
private fun Line(text: AnnotatedString, size: TextUnit, color: Color, bold: Boolean, style: TextStyle) {
    Text(
        text,
        color = color,
        style = style,
        fontSize = size,
        lineHeight = size * 1.1f,
        fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

private fun fitColor(fit: Fit?): Color = when (fit) {
    Fit.Under -> Palette.BandUnder
    Fit.In -> Palette.BandIn
    Fit.Over -> Palette.BandOver
    null -> Palette.TextPrimary
}

private fun formatBand(band: WattRange): String = "${band.low}–${band.high} W"

/** m:ss, or h:mm:ss from an hour. */
private fun formatClock(seconds: Int): String {
    val h = seconds / 3600
    val m = seconds % 3600 / 60
    val s = seconds % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s) else String.format(Locale.US, "%d:%02d", m, s)
}

private const val NO_VALUE = "--"

/** The time left in a step is highlighted for its last this-many seconds. */
private const val LAST_SECONDS = 10

/** How much of what's on the cards shows while the phone is disconnected. */
private const val DIMMED = 0.35f

private val LocalContentAlpha = compositionLocalOf { 1f }

/** The gap between the cards, and between them and the video. */
internal val CARD_GAP = 8.dp

/** A band is short: it gives up most of the gap between its cards and the video to fit the Step card's lines. */
internal val BAND_VIDEO_GAP = CARD_GAP / 4

/** The room around the cards of an overlay docked to [side]: Overscan's margin at the screen's edges, a gap facing the video. */
private fun cardsPadding(side: OverlaySide): PaddingValues = when (side) {
    OverlaySide.Left -> PaddingValues(start = OVERSCAN_SIDE, end = CARD_GAP, top = OVERSCAN_TOP_BOTTOM, bottom = OVERSCAN_TOP_BOTTOM)
    OverlaySide.Right -> PaddingValues(start = CARD_GAP, end = OVERSCAN_SIDE, top = OVERSCAN_TOP_BOTTOM, bottom = OVERSCAN_TOP_BOTTOM)
    OverlaySide.Top -> PaddingValues(start = OVERSCAN_SIDE, end = OVERSCAN_SIDE, top = OVERSCAN_TOP_BOTTOM, bottom = BAND_VIDEO_GAP)
    OverlaySide.Bottom -> PaddingValues(start = OVERSCAN_SIDE, end = OVERSCAN_SIDE, top = BAND_VIDEO_GAP, bottom = OVERSCAN_TOP_BOTTOM)
}

/** The mini profile's height: as much of this as the Step card's lines leave. */
private val PROFILE_MAX = 40.dp
private val PROFILE_MIN = 8.dp

/** The test tag of each card. */
internal const val CARD = "card"

/** The test tag of the Step card's mini profile. */
internal const val MINI_PROFILE = "mini-profile"

/** The Workout the previews and the screenshots draw. */
internal val previewSteps = listOf(
    previewStep(0, 120, WattRange(80, 95), ofSteadyWatts = 0.65),
    previewStep(120, 300, WattRange(125, 140), ofSteadyWatts = 1.0),
    previewStep(300, 420, WattRange(160, 175), ofSteadyWatts = 1.25),
    previewStep(420, 540, WattRange(95, 110), ofSteadyWatts = 0.8),
    previewStep(540, 660, WattRange(160, 175), ofSteadyWatts = 1.25),
    previewStep(660, 780, WattRange(80, 95), ofSteadyWatts = 0.65),
)

private fun previewStep(start: Int, end: Int, watts: WattRange, ofSteadyWatts: Double) =
    OverlayStep(start, end, watts, intensityColor(ofSteadyWatts).toArgb())

private val previewFrame = HubMessage.OverlayFrame(
    watts = 168, wattsFit = Fit.In, averageWatts = 131,
    step = CurrentStep("Interval 2/2", index = 4, WattRange(160, 175), secondsLeft = 8),
    nextStep = NextStep("Cool-down", WattRange(80, 95), lengthSeconds = 120),
    knob = 36, cadenceRpm = 92, cadenceRange = RpmRange(88, 95), cadenceFit = Fit.In,
    heartRateBpm = 151, kcal = 212, elapsedSeconds = 652, remainingSeconds = 128,
)

@Preview(widthDp = 192, heightDp = 540)
@Composable
private fun StripPreview() = TelemetryCards(TelemetryOverlay.Showing(OverlaySide.Right, previewSteps, previewFrame))

@Preview(widthDp = 960, heightDp = 130)
@Composable
private fun BandPreview() = TelemetryCards(TelemetryOverlay.Showing(OverlaySide.Bottom, previewSteps, previewFrame))

@Preview(widthDp = 192, heightDp = 540)
@Composable
private fun FreeRidePreview() = TelemetryCards(
    TelemetryOverlay.Showing(
        OverlaySide.Left,
        steps = emptyList(),
        HubMessage.OverlayFrame(watts = 142, averageWatts = 138, knob = 30, cadenceRpm = 86, heartRateBpm = 128, kcal = 96, elapsedSeconds = 1234),
    ),
)

@Preview(widthDp = 192, heightDp = 540)
@Composable
private fun SignalLostPreview() = TelemetryCards(
    TelemetryOverlay.Showing(
        OverlaySide.Right,
        previewSteps,
        previewFrame.copy(watts = null, wattsFit = null, knob = null, cadenceRpm = null, cadenceRange = null, bikeLost = true, paused = true),
    ),
)

@Preview(widthDp = 192, heightDp = 540)
@Composable
private fun DisconnectedPreview() = TelemetryCards(TelemetryOverlay.Showing(OverlaySide.Right, previewSteps, previewFrame, disconnected = true))
