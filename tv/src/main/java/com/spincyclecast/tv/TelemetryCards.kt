package com.spincyclecast.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spincyclecast.design.CardShape
import com.spincyclecast.design.Palette
import com.spincyclecast.design.tvGlass
import com.spincyclecast.shared.CurrentStep
import com.spincyclecast.shared.Fit
import com.spincyclecast.shared.HubMessage
import com.spincyclecast.shared.OverlaySide
import com.spincyclecast.shared.WattRange
import java.util.Locale

/**
 * The Telemetry Overlay's tiles, drawn from exactly what [overlay]'s frame
 * carries: the step, the next step, the Watts Guide, the cadence gauge and the
 * heart rate. A strip on the left or right stacks them; a band on the top or
 * bottom puts them side by side, the next step after the Watts Guide, where
 * steps arrive. A Free Ride, or a Workout whose steps are done, has no Watts
 * Guide and no next step but a small watts tile, and leaves the rest of the
 * overlay to the video.
 *
 * Each tile is glass over the video, which shows untouched between them. The
 * Watts Guide, cadence and heart rate tiles are tinted green while their number
 * is in range, and fill solid blue under it and coral over it. A source in
 * Signal Lost shows no value with a small red mark, and a paused ride says so.
 * While [TelemetryOverlay.Showing.disconnected], what's on the tiles dims
 * behind a note that the phone is disconnected.
 */
@Composable
fun TelemetryCards(overlay: TelemetryOverlay.Showing, modifier: Modifier = Modifier) {
    val frame = overlay.frame
    val step = frame.step
    Box(modifier.fillMaxSize().padding(cardsPadding(overlay.side))) {
        CompositionLocalProvider(LocalContentAlpha provides if (overlay.disconnected) DIMMED else 1f) {
            if (overlay.side.isStrip) {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(CARD_GAP)) {
                    val tile = Modifier.fillMaxWidth()
                    if (step != null) {
                        StepStripTile(step, frame, tile.height(64.dp))
                        NextStripTile(step, frame, tile.height(48.dp))
                        // The Watts Guide takes the height the others leave.
                        WattsGuideStripTile(overlay, tile.weight(1f))
                    } else {
                        // Taller only where the knob needs a line of its own.
                        NoStepStripTile(overlay, tile.heightIn(min = 64.dp))
                        WattsTile(frame, tile.height(50.dp))
                    }
                    CadenceTile(frame, strip = true, tile.height(84.dp))
                    HeartRateStripTile(frame, tile.height(58.dp))
                }
            } else {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(CARD_GAP)) {
                    val tile = Modifier.fillMaxHeight()
                    StepBandTile(overlay, tile.width(136.dp))
                    if (step != null) {
                        // The Watts Guide takes the width the others leave.
                        WattsGuideBandTile(overlay, tile.weight(1f))
                        NextBandTile(step, frame, tile.width(106.dp))
                    } else {
                        WattsTile(frame, tile.width(106.dp))
                    }
                    CadenceTile(frame, strip = false, tile.width(118.dp))
                    HeartRateBandTile(frame, tile.width(118.dp))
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
 * Time left in the step large, with the knob at its right; below them the
 * step's name and the time left in the ride, or that it is paused.
 */
@Composable
private fun StepStripTile(step: CurrentStep, frame: HubMessage.OverlayFrame, modifier: Modifier) = Tile(modifier) {
    Column(Modifier.fillMaxSize().padding(horizontal = 10.dp), verticalArrangement = Arrangement.Center) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Big(formatClock(step.secondsLeft))
            Column(horizontalAlignment = Alignment.End) {
                Line(stringResource(R.string.knob_label), 13.sp)
                Line(knobValue(frame), 13.sp, FontWeight.SemiBold)
            }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Small(step.name, FontWeight.SemiBold, OverlayWords)
            LeftInRide(frame)
        }
    }
}

/** As [StepStripTile], for a Free Ride or a Workout whose steps are done: the time ridden, what the ride is, and the knob. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NoStepStripTile(overlay: TelemetryOverlay.Showing, modifier: Modifier) = Tile(modifier) {
    val frame = overlay.frame
    Column(Modifier.align(Alignment.Center).fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Big(formatClock(frame.elapsedSeconds))
            if (frame.paused) Paused()
        }
        FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Small(rideName(overlay), FontWeight.SemiBold, OverlayWords)
            Small(stringResource(R.string.knob, knobValue(frame)))
        }
    }
}

/** What [StepStripTile] or [NoStepStripTile] shows, a line each. */
@Composable
private fun StepBandTile(overlay: TelemetryOverlay.Showing, modifier: Modifier) = Tile(modifier) {
    val frame = overlay.frame
    val step = frame.step
    Column(Modifier.fillMaxSize().padding(horizontal = 10.dp), Arrangement.spacedBy(3.dp, Alignment.CenterVertically)) {
        Big(formatClock(step?.secondsLeft ?: frame.elapsedSeconds))
        Small(step?.name ?: rideName(overlay), FontWeight.SemiBold, OverlayWords)
        LeftInRide(frame)
        Small(stringResource(R.string.knob, knobValue(frame)))
    }
}

/** The time left in the ride while a step is ridden; "Paused" in its place while the ride is. */
@Composable
private fun LeftInRide(frame: HubMessage.OverlayFrame) {
    val left = frame.remainingSeconds?.takeIf { frame.step != null }
    when {
        frame.paused -> Paused()
        left != null -> Small(stringResource(R.string.time_left, formatClock(left)))
    }
}

@Composable
private fun Paused() = Line(stringResource(R.string.paused), SMALL, FontWeight.Bold, color = Palette.Highlight)

@Composable
private fun rideName(overlay: TelemetryOverlay.Showing): String =
    stringResource(if (overlay.steps.isEmpty()) R.string.free_ride else R.string.workout_complete)

/** The knob now, and the one to turn it to while it needs turning. */
@Composable
private fun knobValue(frame: HubMessage.OverlayFrame): String {
    val now = frame.knob?.toString() ?: NO_VALUE
    val hint = frame.knobHint
    val turn = frame.knobFit == Fit.Under || frame.knobFit == Fit.Over
    return if (turn && hint != null) stringResource(R.string.knob_turn, now, hint) else now
}

/** The step after this one, or the finish, filled yellow for the last [SOON_SECONDS] of this one. */
@Composable
private fun NextStripTile(step: CurrentStep, frame: HubMessage.OverlayFrame, modifier: Modifier) =
    Tile(modifier, tag = NEXT_TILE, fill = nextFill(step)) {
        val next = frame.nextStep
        Column(Modifier.fillMaxSize().padding(horizontal = 10.dp), verticalArrangement = Arrangement.Center) {
            Small(stringResource(R.string.next_step, next?.name ?: stringResource(R.string.finish)), FontWeight.SemiBold, OverlayWords)
            next?.let { Small(stringResource(R.string.dot_joined, formatWatts(it.watts), formatClock(it.lengthSeconds))) }
        }
    }

/** What [NextStripTile] shows, a line each. */
@Composable
private fun NextBandTile(step: CurrentStep, frame: HubMessage.OverlayFrame, modifier: Modifier) =
    Tile(modifier, tag = NEXT_TILE, fill = nextFill(step)) {
        val next = frame.nextStep
        Column(Modifier.fillMaxSize().padding(horizontal = 10.dp), Arrangement.spacedBy(4.dp, Alignment.CenterVertically)) {
            Small(stringResource(R.string.next_label))
            Line(next?.name ?: stringResource(R.string.finish), 15.sp, FontWeight.Bold, style = OverlayWords)
            next?.let {
                Small(formatWatts(it.watts), FontWeight.SemiBold)
                Small(formatClock(it.lengthSeconds))
            }
        }
    }

private fun nextFill(step: CurrentStep) = if (step.secondsLeft <= SOON_SECONDS) TileFill.Soon else TileFill.None

/** The chart, with the watts now below it. */
@Composable
private fun WattsGuideStripTile(overlay: TelemetryOverlay.Showing, modifier: Modifier) {
    val fill = fitFill(overlay.frame.wattsFit)
    Tile(modifier, tag = WATTS_TILE, fill = fill) {
        Column(Modifier.fillMaxSize()) {
            WattsGuide(overlay.steps, overlay.frame, upwards = true, fill.solid, Modifier.fillMaxWidth().weight(1f))
            Box(Modifier.fillMaxWidth().height(44.dp).padding(horizontal = 10.dp), Alignment.CenterStart) { Watts(overlay.frame) }
        }
    }
}

/** The chart, with the watts now left of it. */
@Composable
private fun WattsGuideBandTile(overlay: TelemetryOverlay.Showing, modifier: Modifier) {
    val fill = fitFill(overlay.frame.wattsFit)
    Tile(modifier, tag = WATTS_TILE, fill = fill) {
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxHeight().width(100.dp).padding(start = 10.dp), Alignment.CenterStart) { Watts(overlay.frame) }
            WattsGuide(overlay.steps, overlay.frame, upwards = false, fill.solid, Modifier.fillMaxHeight().weight(1f))
        }
    }
}

/** The watts on their own, for a ride with no steps to chart. */
@Composable
private fun WattsTile(frame: HubMessage.OverlayFrame, modifier: Modifier) =
    Tile(modifier, tag = WATTS_TILE, fill = fitFill(frame.wattsFit)) {
        Box(Modifier.fillMaxSize().padding(horizontal = 10.dp), Alignment.CenterStart) { Watts(frame) }
    }

@Composable
private fun Watts(frame: HubMessage.OverlayFrame) =
    Reading(frame.watts, stringResource(R.string.unit_watts), frame.bikeLost, 34.sp)

@Composable
private fun CadenceTile(frame: HubMessage.OverlayFrame, strip: Boolean, modifier: Modifier) {
    val fill = fitFill(frame.cadenceFit)
    Tile(modifier, tag = CADENCE_TILE, fill = fill) {
        CadenceGauge(frame, if (strip) 45.dp else 42.dp, fill.solid, Modifier.align(Alignment.Center))
    }
}

/** Beats per minute with the chart at its right, and the calories so far below. */
@Composable
private fun HeartRateStripTile(frame: HubMessage.OverlayFrame, modifier: Modifier) {
    val fill = fitFill(frame.heartRateFit)
    Tile(modifier, tag = HEART_RATE_TILE, fill = fill) {
        Column(Modifier.fillMaxSize().padding(horizontal = 10.dp), verticalArrangement = Arrangement.Center) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(92.dp)) { HeartRate(frame) }
                HeartRateChart(frame, fill.solid, Modifier.weight(1f).height(28.dp))
            }
            Calories(frame)
        }
    }
}

/** What [HeartRateStripTile] shows, one above the other. */
@Composable
private fun HeartRateBandTile(frame: HubMessage.OverlayFrame, modifier: Modifier) {
    val fill = fitFill(frame.heartRateFit)
    Tile(modifier, tag = HEART_RATE_TILE, fill = fill) {
        Column(Modifier.fillMaxSize().padding(horizontal = 10.dp), verticalArrangement = Arrangement.Center) {
            HeartRate(frame)
            Spacer(Modifier.height(4.dp))
            HeartRateChart(frame, fill.solid, Modifier.fillMaxWidth().height(42.dp))
            Spacer(Modifier.height(4.dp))
            Calories(frame)
        }
    }
}

@Composable
private fun HeartRate(frame: HubMessage.OverlayFrame) =
    Reading(frame.heartRateBpm, stringResource(R.string.unit_bpm), frame.heartRateLost, 27.sp)

@Composable
private fun Calories(frame: HubMessage.OverlayFrame) = Small(stringResource(R.string.calories, frame.kcal))

/** A number with its unit; "--" with a red mark while its source is [lost]. */
@Composable
private fun Reading(value: Int?, unit: String, lost: Boolean, size: TextUnit) {
    Row {
        Line(value?.toString() ?: NO_VALUE, size, FontWeight.Bold, Modifier.alignByBaseline())
        if (lost) LostMark(Modifier.align(Alignment.CenterVertically))
        Spacer(Modifier.width(4.dp))
        Small(unit, modifier = Modifier.alignByBaseline())
    }
}

/** What a tile's glass is covered with, and the colour everything written or drawn on it takes. */
private enum class TileFill(val color: Color, val ink: Color, val solid: Boolean) {
    /** Plain glass: nothing to judge. */
    None(Color.Transparent, Palette.TextPrimary, solid = false),
    InRange(Palette.InRangeTint, Palette.TextPrimary, solid = false),
    Under(Palette.BandUnder, Palette.OnSolidFill, solid = true),
    Over(Palette.BandOver, Palette.OnSolidFill, solid = true),

    /** The next step is about to start. */
    Soon(Palette.Highlight, Palette.OnSolidFill, solid = true),
}

private fun fitFill(fit: Fit?): TileFill = when (fit) {
    Fit.Under -> TileFill.Under
    Fit.In -> TileFill.InRange
    Fit.Over -> TileFill.Over
    null -> TileFill.None
}

/** One tile's glass, with [content] on its [fill]; [tag] names the filled part to tests. */
@Composable
private fun Tile(modifier: Modifier, tag: String = "", fill: TileFill = TileFill.None, content: @Composable BoxScope.() -> Unit) {
    CompositionLocalProvider(LocalInk provides fill.ink) {
        Box(modifier.testTag(CARD).tvGlass(), propagateMinConstraints = true) {
            // The alpha goes inside the glass: over bright video a faded tile leaves its numbers unreadable.
            Box(
                Modifier.testTag(tag).alpha(LocalContentAlpha.current).clip(CardShape).background(fill.color),
                content = content,
            )
        }
    }
}

/** The small red mark beside a number whose source is in Signal Lost. */
@Composable
internal fun LostMark(modifier: Modifier = Modifier) {
    Box(modifier.padding(start = 5.dp).size(10.dp).background(Palette.Lost, CircleShape))
}

/** A tile's countdown or time ridden: smaller from an hour, to stay whole beside what else is on its line. */
@Composable
private fun Big(clock: String) = Line(clock, if (clock.length > "48:12".length) 28.sp else 34.sp, FontWeight.Bold)

@Composable
private fun Small(
    text: String,
    weight: FontWeight = FontWeight.Normal,
    style: TextStyle = OverlayText,
    modifier: Modifier = Modifier,
) = Line(text, SMALL, weight, modifier, style, lineHeight = SMALL * 1.2f)

/** One line of an overlay tile, in the tile's ink. */
@Composable
internal fun Line(
    text: String,
    size: TextUnit,
    weight: FontWeight = FontWeight.Normal,
    modifier: Modifier = Modifier,
    style: TextStyle = OverlayText,
    color: Color = LocalInk.current,
    lineHeight: TextUnit = size * 1.1f,
) {
    Text(
        text,
        modifier,
        color = color,
        style = style,
        fontSize = size,
        lineHeight = lineHeight,
        fontWeight = weight,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** "108–128", as the Watts Guide labels a step. */
internal fun formatBand(band: WattRange): String = "${band.low}–${band.high}"

private fun formatWatts(band: WattRange): String = "${formatBand(band)} W"

/** m:ss, or h:mm:ss from an hour. */
private fun formatClock(seconds: Int): String {
    val h = seconds / 3600
    val m = seconds % 3600 / 60
    val s = seconds % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s) else String.format(Locale.US, "%d:%02d", m, s)
}

internal const val NO_VALUE = "--"

private val SMALL = 14.sp

/** The next step's tile fills for the last this-many seconds of the step being ridden. */
private const val SOON_SECONDS = 10

/** How much of what's on the tiles shows while the phone is disconnected. */
private const val DIMMED = 0.35f

private val LocalContentAlpha = compositionLocalOf { 1f }

/** What the tile being drawn is written and drawn in: white, or dark on a solid fill. */
internal val LocalInk = compositionLocalOf { Palette.TextPrimary }

/** The gap between the tiles, and between them and the video. */
internal val CARD_GAP = 8.dp

/** A band is short: it gives up most of the gap between its tiles and the video for height. */
internal val BAND_VIDEO_GAP = CARD_GAP / 4

/** The room around the tiles of an overlay docked to [side]: Overscan's margin at the screen's edges, a gap facing the video. */
private fun cardsPadding(side: OverlaySide): PaddingValues = when (side) {
    OverlaySide.Left -> PaddingValues(start = OVERSCAN_SIDE, end = CARD_GAP, top = OVERSCAN_TOP_BOTTOM, bottom = OVERSCAN_TOP_BOTTOM)
    OverlaySide.Right -> PaddingValues(start = CARD_GAP, end = OVERSCAN_SIDE, top = OVERSCAN_TOP_BOTTOM, bottom = OVERSCAN_TOP_BOTTOM)
    OverlaySide.Top -> PaddingValues(start = OVERSCAN_SIDE, end = OVERSCAN_SIDE, top = OVERSCAN_TOP_BOTTOM, bottom = BAND_VIDEO_GAP)
    OverlaySide.Bottom -> PaddingValues(start = OVERSCAN_SIDE, end = OVERSCAN_SIDE, top = BAND_VIDEO_GAP, bottom = OVERSCAN_TOP_BOTTOM)
}

/** The test tag of each tile's glass. */
internal const val CARD = "card"

/** The test tags of the tiles that change colour. */
internal const val NEXT_TILE = "next-tile"
internal const val WATTS_TILE = "watts-tile"
internal const val CADENCE_TILE = "cadence-tile"
internal const val HEART_RATE_TILE = "heart-rate-tile"
