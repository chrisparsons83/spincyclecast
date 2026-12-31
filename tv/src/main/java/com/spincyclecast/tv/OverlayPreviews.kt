package com.spincyclecast.tv

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.spincyclecast.shared.BpmBand
import com.spincyclecast.shared.CurrentStep
import com.spincyclecast.shared.Fit
import com.spincyclecast.shared.HubMessage
import com.spincyclecast.shared.NextStep
import com.spincyclecast.shared.OverlaySide
import com.spincyclecast.shared.OverlayStep
import com.spincyclecast.shared.RpmBand
import com.spincyclecast.shared.WattRange
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

/** The Workout the previews and the screenshots draw: 30 minutes of Intervals at 140 W Steady Watts. */
internal val previewSteps: List<OverlayStep> = buildList {
    add(OverlayStep(0, 120, WattRange(84, 98)))
    add(OverlayStep(120, 300, WattRange(133, 147)))
    repeat(6) { rep ->
        val start = 300 + rep * 120
        add(OverlayStep(start, start + 60, WattRange(182, 217)))
        add(OverlayStep(start + 60, start + 120, WattRange(112, 133)))
    }
    add(OverlayStep(1020, 1680, WattRange(133, 147)))
    add(OverlayStep(1680, 1800, WattRange(84, 98)))
}

/** A quarter of a minute into the second interval, every number in range. */
internal val previewFrame = HubMessage.OverlayFrame(
    watts = 198, wattsFit = Fit.In, recentWatts = previewTrace(from = 122, to = 198, wobble = 3),
    step = CurrentStep("Interval 2/6", secondsLeft = 45),
    nextStep = NextStep("Recovery", WattRange(112, 133), lengthSeconds = 60),
    knob = 32, cadenceRpm = 101, cadenceBand = RpmBand(99, 106), cadenceFit = Fit.In,
    heartRateBpm = 151, recentHeartRates = previewTrace(from = 142, to = 151, wobble = 0), kcal = 82,
    elapsedSeconds = 435, remainingSeconds = 1365,
)

/** [previewFrame] ridden too hard. */
internal val previewOver = previewFrame.copy(watts = 231, wattsFit = Fit.Over, recentWatts = previewTrace(from = 122, to = 231, wobble = 3))

/** [previewFrame] with the bike in Signal Lost for the last few seconds. */
internal val previewBikeLost = previewFrame.copy(
    watts = null, wattsFit = null, recentWatts = previewFrame.recentWatts.dropLast(4) + List(4) { null },
    knob = null, cadenceRpm = null, cadenceBand = null, cadenceFit = null, bikeLost = true,
)

/** 30 seconds climbing from about [from] to end at [to], a little unsteady. */
private fun previewTrace(from: Int, to: Int, wobble: Int): List<Int> = List(30) { second ->
    val climbed = 1 / (1 + exp((17 - second) / 1.6))
    if (second == 29) to else (from + (to - from) * climbed + sin(second * 0.9) * wobble).roundToInt()
}

@Preview(widthDp = 208, heightDp = 540)
@Composable
private fun StripPreview() = TelemetryCards(TelemetryOverlay.Showing(OverlaySide.Right, previewSteps, previewFrame))

@Preview(widthDp = 960, heightDp = 144)
@Composable
private fun BandPreview() = TelemetryCards(TelemetryOverlay.Showing(OverlaySide.Bottom, previewSteps, previewOver))

@Preview(widthDp = 960, heightDp = 144)
@Composable
private fun EndurancePreview() = TelemetryCards(
    TelemetryOverlay.Showing(
        OverlaySide.Bottom,
        listOf(OverlayStep(0, 120, WattRange(84, 98)), OverlayStep(120, 1680, WattRange(133, 147)), OverlayStep(1680, 1800, WattRange(84, 98))),
        HubMessage.OverlayFrame(
            watts = 126, wattsFit = Fit.Under, recentWatts = previewTrace(from = 136, to = 126, wobble = 2),
            step = CurrentStep("Endurance", secondsLeft = 1050),
            nextStep = NextStep("Cool-down", WattRange(84, 98), lengthSeconds = 120),
            knob = 34, knobHint = 38, knobFit = Fit.Under, cadenceRpm = 86, cadenceBand = RpmBand(80, 95), cadenceFit = Fit.In,
            heartRateBpm = 126, heartRateFit = Fit.In, recentHeartRates = previewTrace(from = 122, to = 126, wobble = 0),
            enduranceHrBand = BpmBand(120, 130), kcal = 88, elapsedSeconds = 630, remainingSeconds = 1170,
        ),
    ),
)

@Preview(widthDp = 208, heightDp = 540)
@Composable
private fun FreeRidePreview() = TelemetryCards(
    TelemetryOverlay.Showing(
        OverlaySide.Left,
        steps = emptyList(),
        HubMessage.OverlayFrame(
            watts = 142, knob = 30, cadenceRpm = 86,
            heartRateBpm = 128, recentHeartRates = previewTrace(from = 124, to = 128, wobble = 0), kcal = 96, elapsedSeconds = 1234,
        ),
    ),
)

@Preview(widthDp = 208, heightDp = 540)
@Composable
private fun SignalLostPreview() = TelemetryCards(TelemetryOverlay.Showing(OverlaySide.Right, previewSteps, previewBikeLost.copy(paused = true)))

@Preview(widthDp = 208, heightDp = 540)
@Composable
private fun DisconnectedPreview() = TelemetryCards(TelemetryOverlay.Showing(OverlaySide.Right, previewSteps, previewFrame, disconnected = true))
