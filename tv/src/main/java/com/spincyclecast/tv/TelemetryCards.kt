package com.spincyclecast.tv

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spincyclecast.shared.CurrentStep
import com.spincyclecast.shared.Fit
import com.spincyclecast.shared.HubMessage
import com.spincyclecast.shared.NextStep
import com.spincyclecast.shared.OverlaySide
import com.spincyclecast.shared.OverlayStep
import com.spincyclecast.shared.WattRange
import java.util.Locale

/**
 * The Telemetry Overlay's Step, Watts, Bike and Body cards, drawn from
 * exactly what [overlay]'s frame carries: stacked in a strip on the left or
 * right, side by side in a band on the top or bottom, where the Step card's
 * profile squashes into a thin bar. Sized to read from the couch. A source in
 * Signal Lost shows no value with a small red mark, and a paused ride says so.
 * While [TelemetryOverlay.Showing.disconnected], the cards dim behind a note
 * that the phone is disconnected.
 */
@Composable
fun TelemetryCards(overlay: TelemetryOverlay.Showing, modifier: Modifier = Modifier) {
    val frame = overlay.frame
    val strip = overlay.side.isStrip
    val cards: List<@Composable (Modifier) -> Unit> = listOf(
        { StepCard(frame, overlay.steps, profileHeight = if (strip) 40.dp else 8.dp, it) },
        { WattsCard(frame, it) },
        { BikeCard(frame, it) },
        { BodyCard(frame, it) },
    )
    val spacing = Arrangement.spacedBy(CARD_GAP)
    Box(modifier.fillMaxSize().background(BACKDROP).padding(CARD_GAP)) {
        Box(Modifier.fillMaxSize().alpha(if (overlay.disconnected) DIMMED else 1f)) {
            if (strip) {
                Column(Modifier.fillMaxSize(), verticalArrangement = spacing) {
                    cards.forEachIndexed { index, card -> card(Modifier.fillMaxWidth().weight(if (index == 0) 1.4f else 1f)) }
                }
            } else {
                Row(Modifier.fillMaxSize(), horizontalArrangement = spacing) {
                    cards.forEachIndexed { index, card -> card(Modifier.fillMaxSize().weight(if (index == 0) 1.4f else 1f)) }
                }
            }
        }
        if (overlay.disconnected) {
            Text(
                stringResource(R.string.phone_disconnected),
                Modifier.align(Alignment.Center).background(CARD, RoundedCornerShape(12.dp)).padding(12.dp),
                color = Color.White,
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
 * makes elapsed/remaining the big number.
 */
@Composable
private fun StepCard(frame: HubMessage.OverlayFrame, steps: List<OverlayStep>, profileHeight: Dp, modifier: Modifier) {
    val step = frame.step
    Card(modifier) {
        if (frame.paused) Line(stringResource(R.string.paused), 24.sp, HIGHLIGHT, bold = true)
        if (step != null) {
            Big(formatClock(step.secondsLeft), color = if (step.secondsLeft <= LAST_SECONDS) HIGHLIGHT else Color.White)
            Small(stepLine(step), bold = true)
        } else {
            Big(elapsedRemaining(frame))
            if (steps.isNotEmpty()) Small(stringResource(R.string.workout_complete), bold = true)
        }
        if (steps.isNotEmpty()) {
            MiniProfile(steps, frame.elapsedSeconds, Modifier.fillMaxWidth().height(profileHeight).padding(vertical = 2.dp))
        }
        frame.nextStep?.let { Small(nextStepLine(it)) }
        if (step != null) Small(elapsedRemaining(frame))
    }
}

/** Current watts large, coloured under/in/over its band, with the band and the ride average. */
@Composable
private fun WattsCard(frame: HubMessage.OverlayFrame, modifier: Modifier) {
    Card(modifier) {
        Row(verticalAlignment = Alignment.Bottom) {
            Big(frame.watts?.toString() ?: NO_VALUE, color = fitColor(frame.wattsFit))
            if (frame.bikeLost) LostMark()
            Small(stringResource(R.string.unit_watts))
        }
        frame.step?.let { Small(formatBand(it.watts), bold = true) }
        Small(stringResource(R.string.average_watts, frame.averageWatts?.toString() ?: NO_VALUE))
    }
}

/** Knob with this step's hinted knob, cadence with its hinted rpm, each coloured in/out. */
@Composable
private fun BikeCard(frame: HubMessage.OverlayFrame, modifier: Modifier) {
    Card(modifier) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Medium(stringResource(R.string.knob, frame.knob?.toString() ?: NO_VALUE), color = fitColor(frame.knobFit))
            if (frame.bikeLost) LostMark()
            frame.knobHint?.let { Small(stringResource(R.string.knob_hint, it)) }
        }
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Medium(stringResource(R.string.cadence, frame.cadenceRpm?.toString() ?: NO_VALUE), color = fitColor(frame.cadenceFit))
            if (frame.bikeLost) LostMark()
            frame.cadenceHintRpm?.let { Small(stringResource(R.string.cadence_hint, it)) }
        }
    }
}

/** HR large, coloured against the Endurance HR band on Endurance rides, and kcal so far. */
@Composable
private fun BodyCard(frame: HubMessage.OverlayFrame, modifier: Modifier) {
    Card(modifier) {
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
        drawRect(Color.White, topLeft = Offset(marker - markerWidth / 2, 0f), size = Size(markerWidth, size.height))
    }
}

@Composable
private fun Card(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.background(CARD, RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.Center,
        content = content,
    )
}

/** The small red mark beside a number whose source is in Signal Lost. */
@Composable
private fun LostMark() {
    Box(Modifier.padding(horizontal = 6.dp, vertical = 10.dp).size(10.dp).background(LOST, CircleShape))
}

@Composable
private fun Big(text: String, color: Color = Color.White) = Line(text, 44.sp, color, bold = true)

@Composable
private fun Medium(text: String, color: Color = Color.White) = Line(text, 30.sp, color, bold = true)

@Composable
private fun Small(text: String, bold: Boolean = false) = Line(text, 17.sp, SECONDARY, bold)

@Composable
private fun Line(text: String, size: TextUnit, color: Color, bold: Boolean) {
    Text(
        text,
        color = color,
        fontSize = size,
        lineHeight = size * 1.1f,
        fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun stepLine(step: CurrentStep): String = stringResource(R.string.step_line, step.name, formatBand(step.watts))

@Composable
private fun nextStepLine(next: NextStep): String =
    stringResource(R.string.next_step, next.name, formatBand(next.watts), formatClock(next.lengthSeconds))

@Composable
private fun elapsedRemaining(frame: HubMessage.OverlayFrame): String {
    val elapsed = formatClock(frame.elapsedSeconds)
    val remaining = frame.remainingSeconds ?: return elapsed
    return stringResource(R.string.elapsed_remaining, elapsed, formatClock(remaining))
}

private fun fitColor(fit: Fit?): Color = when (fit) {
    Fit.Under -> UNDER
    Fit.In -> IN
    Fit.Over -> OVER
    null -> Color.White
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

/** How much of the cards shows through while the phone is disconnected. */
private const val DIMMED = 0.35f

private val CARD_GAP = 8.dp
private val BACKDROP = Color(0x99000000)
private val CARD = Color(0xCC1B1F24)
private val SECONDARY = Color(0xFFD5DAE0)
private val HIGHLIGHT = Color(0xFFFFD43B)
private val LOST = Color(0xFFFF3B30)
private val UNDER = Color(0xFF5AB0FF)
private val IN = Color(0xFF5BD46A)
private val OVER = Color(0xFFFF6B4A)

private val previewSteps = listOf(
    OverlayStep(0, 480, WattRange(80, 95), 0xFF3B7DD8.toInt()),
    OverlayStep(480, 600, WattRange(160, 175), 0xFFD9443A.toInt()),
    OverlayStep(600, 720, WattRange(95, 110), 0xFF35B6D4.toInt()),
    OverlayStep(720, 840, WattRange(160, 175), 0xFFD9443A.toInt()),
    OverlayStep(840, 1140, WattRange(80, 95), 0xFF3B7DD8.toInt()),
)

private val previewFrame = HubMessage.OverlayFrame(
    watts = 168, wattsFit = Fit.In, averageWatts = 131,
    step = CurrentStep("Interval 2/2", index = 3, WattRange(160, 175), secondsLeft = 8),
    nextStep = NextStep("Cool-down", WattRange(80, 95), lengthSeconds = 300),
    knob = 36, knobHint = 38, knobFit = Fit.Under, cadenceRpm = 92, cadenceHintRpm = 90, cadenceFit = Fit.In,
    heartRateBpm = 151, kcal = 212, elapsedSeconds = 832, remainingSeconds = 308,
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
        previewFrame.copy(watts = null, wattsFit = null, knob = null, cadenceRpm = null, bikeLost = true, paused = true),
    ),
)

@Preview(widthDp = 192, heightDp = 540)
@Composable
private fun DisconnectedPreview() = TelemetryCards(TelemetryOverlay.Showing(OverlaySide.Right, previewSteps, previewFrame, disconnected = true))
