package com.spincyclecast.tv

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spincyclecast.design.Palette
import com.spincyclecast.shared.HubMessage
import com.spincyclecast.shared.RpmBand
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The cadence on a half-circle of [radius] with the target always in the
 * middle: the needle straight up is on target, left of it means spin faster
 * and right means slow down. The step's Cadence Band is a green section of the
 * arc (dark on a tile filled solid) with its ends' numbers just outside; with
 * none, the arc is a fixed 50 to 110 rpm. The needle and the section's width
 * ease to a new place, so a new step shows as a swing, while every number
 * changes at once. With no cadence there is no needle.
 */
@Composable
internal fun CadenceGauge(frame: HubMessage.OverlayFrame, radius: Dp, onSolidFill: Boolean, modifier: Modifier = Modifier) {
    val ink = LocalInk.current
    val band = frame.cadenceBand
    // Small enough to stay inside the needle all the way round.
    val numberSize = (radius.value * 0.6f).sp
    Box(modifier.fillMaxWidth().height(radius + ABOVE_ARC + BELOW_CENTRE)) {
        Canvas(Modifier.fillMaxSize()) { drawArcPart(0f..1f, radius, ink.copy(alpha = 0.25f)) }
        if (band != null) BandSection(band, radius, if (onSolidFill) ink else Palette.BandIn)
        frame.cadenceRpm?.let { Needle(gaugePosition(it, band), radius) }
        Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 3.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Line(frame.cadenceRpm?.toString() ?: NO_VALUE, numberSize, FontWeight.Bold, lineHeight = numberSize)
                if (frame.bikeLost) LostMark()
            }
            Line(stringResource(R.string.unit_rpm), 13.sp, lineHeight = 15.sp)
        }
    }
}

/** The Cadence Band on the arc, at least 1 rpm wide so it always shows, and its low and high just outside the two ends. */
@Composable
private fun BandSection(band: RpmBand, radius: Dp, color: Color) {
    val halfWidth by animateFloatAsState(
        ((band.high - band.low).coerceAtLeast(1) / 2f / (2 * REACH_RPM)).coerceAtMost(0.5f),
        tween(EASE_MILLIS),
        label = "Cadence Band",
    )
    Canvas(Modifier.fillMaxSize()) { drawArcPart(0.5f - halfWidth..0.5f + halfWidth, radius, color) }
    BandEnd(band.low, radius) { 0.5f - halfWidth }
    BandEnd(band.high, radius) { 0.5f + halfWidth }
}

/** One end's number, outside the arc at [position] and growing away from the middle, so a narrow band's two never meet. */
@Composable
private fun BandEnd(rpm: Int, radius: Dp, position: () -> Float) {
    Line(
        rpm.toString(),
        13.sp,
        FontWeight.SemiBold,
        Modifier.layout { measurable, constraints ->
            val text = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
            layout(constraints.maxWidth, constraints.maxHeight) {
                val at = position()
                val gauge = Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
                val end = onArc(gauge, at, radius.toPx(), beyond = LABEL_BEYOND.toPx())
                val away = 2.dp.toPx()
                val x = if (at < 0.5f) end.x - away - text.width else end.x + away
                text.place(
                    x.roundToInt().coerceIn(0, constraints.maxWidth - text.width),
                    (end.y + LABEL_DROP.toPx()).roundToInt() - text.height,
                )
            }
        },
    )
}

/** The needle, easing to [position]; it starts in place each time there is a cadence to show again. */
@Composable
private fun Needle(position: Float, radius: Dp) {
    val ink = LocalInk.current
    val eased by animateFloatAsState(position, tween(EASE_MILLIS), label = "needle")
    Canvas(
        Modifier.fillMaxSize().testTag(NEEDLE).semantics { progressBarRangeInfo = ProgressBarRangeInfo(eased, 0f..1f) },
    ) {
        drawLine(
            ink,
            onArc(size, eased, radius.toPx(), beyond = -7.dp.toPx()),
            onArc(size, eased, radius.toPx(), beyond = 3.dp.toPx()),
            strokeWidth = 4.dp.toPx(),
            cap = StrokeCap.Round,
        )
    }
}

/** Where [rpm] is along the arc, from 0 at its left end to 1 at its right, stopping at both. */
internal fun gaugePosition(rpm: Int, band: RpmBand?): Float {
    val arc = if (band == null) {
        NO_BAND_ARC
    } else {
        val middle = (band.low + band.high) / 2f
        middle - REACH_RPM..middle + REACH_RPM
    }
    return ((rpm - arc.start) / (arc.endInclusive - arc.start)).coerceIn(0f, 1f)
}

/** The point at [position] along a gauge's arc, [beyond] outside it, in a gauge of size [gauge]. */
private fun Density.onArc(gauge: Size, position: Float, radius: Float, beyond: Float): Offset {
    val angle = PI * (1 - position)
    val reach = radius + beyond
    return Offset(gauge.width / 2 + reach * cos(angle).toFloat(), gauge.height - BELOW_CENTRE.toPx() - reach * sin(angle).toFloat())
}

private fun DrawScope.drawArcPart(part: ClosedFloatingPointRange<Float>, radius: Dp, color: Color) {
    val r = radius.toPx()
    drawArc(
        color,
        startAngle = 180f + 180f * part.start,
        sweepAngle = 180f * (part.endInclusive - part.start),
        useCenter = false,
        topLeft = Offset(size.width / 2 - r, size.height - BELOW_CENTRE.toPx() - r),
        size = Size(2 * r, 2 * r),
        style = Stroke(8.dp.toPx()),
    )
}

/** How far the arc covers either side of the middle of the Cadence Band. */
private const val REACH_RPM = 25f

/** The arc with no Cadence Band. */
private val NO_BAND_ARC = 50f..110f

/** How long the needle and the Cadence Band's section take to reach a new place. */
private const val EASE_MILLIS = 500

/** The room for the band's numbers above the arc, and for "rpm" below its centre. */
private val ABOVE_ARC = 23.dp
private val BELOW_CENTRE = 16.dp

/** How far outside the arc a band's number sits, clear of the needle, and how far its line hangs below that. */
private val LABEL_BEYOND = 10.dp
private val LABEL_DROP = 5.dp

/** The test tag of the needle, whose progress is how far along the arc it is. */
internal const val NEEDLE = "needle"
