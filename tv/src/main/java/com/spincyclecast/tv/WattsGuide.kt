package com.spincyclecast.tv

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import com.spincyclecast.design.Palette
import com.spincyclecast.shared.HubMessage
import com.spincyclecast.shared.OverlayStep
import com.spincyclecast.shared.RECENT_SECONDS
import com.spincyclecast.shared.WattRange

/**
 * The Watts Guide's chart: the last 30 seconds and the next 2 minutes of the
 * ride clock, at one scale either side of a fixed now line. [upwards], time
 * runs up and more watts is further right, so steps come down from the top;
 * otherwise time runs right and more watts is higher, so they come in from the
 * right. The watts scale is the same all ride. Each step is a block as long as
 * it lasts and as wide as its watt band, labelled with the band while it is
 * ridden or to come. The rider is a white line through the last 30 seconds,
 * broken where a second has no value, and a dot on the now line at the watts
 * now. On a tile filled solid ([onSolidFill]) all but the rider turns dark.
 */
@Composable
internal fun WattsGuide(
    steps: List<OverlayStep>,
    frame: HubMessage.OverlayFrame,
    upwards: Boolean,
    onSolidFill: Boolean,
    modifier: Modifier = Modifier,
) {
    val scale = remember(steps) { wattsScale(steps) }
    val measurer = rememberTextMeasurer()
    val ink = LocalInk.current
    val labelStyle = OverlayText.copy(color = ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    Canvas(modifier) {
        val guide = GuideGeometry(size, upwards, scale, EDGE.toPx())
        val gap = STEP_GAP.toPx()
        val blocks = guide.blocks(steps, frame.elapsedSeconds)
        for (block in blocks) {
            val area = guide.shortened(block.area, gap)
            drawRoundRect(blockColor(block.time, onSolidFill), area.topLeft, area.size, CornerRadius(3.dp.toPx()))
        }
        val nowLine = guide.nowLine(NOW_LINE.toPx())
        drawRect(ink.copy(alpha = 0.7f), nowLine.topLeft, nowLine.size)
        drawTrace(guide.trace(frame.recentWatts), Palette.GuideRider, 3.dp.toPx())
        for (block in blocks) {
            val text = measurer.measure(formatBand(block.watts), labelStyle)
            guide.labelAt(block, text.size.toSize(), LABEL_GAP.toPx())?.let { drawText(text, topLeft = it) }
        }
        frame.watts?.let {
            val dot = guide.at(0f, it.toFloat())
            drawCircle(Palette.Base, DOT.toPx() + 1.dp.toPx(), dot)
            drawCircle(Palette.GuideRider, DOT.toPx() - 1.dp.toPx(), dot)
        }
    }
}

private fun blockColor(time: StepTime, onSolidFill: Boolean): Color = when (time) {
    StepTime.Past -> if (onSolidFill) Palette.GuidePastOnSolidFill else Palette.GuidePast
    StepTime.Current -> if (onSolidFill) Palette.GuideCurrentOnSolidFill else Palette.GuideCurrent
    StepTime.Upcoming -> if (onSolidFill) Palette.GuideUpcomingOnSolidFill else Palette.GuideUpcoming
}

/** Draws each of [runs] as an unbroken line; a run of one point is a dot as wide as the line. */
internal fun DrawScope.drawTrace(runs: List<List<Offset>>, color: Color, width: Float) {
    val path = Path()
    for (run in runs) {
        path.moveTo(run.first().x, run.first().y)
        run.forEach { path.lineTo(it.x, it.y) }
    }
    drawPath(path, color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** Where a step stands to the now line. */
internal enum class StepTime { Past, Current, Upcoming }

/** What the Watts Guide draws of one step: the part of it in view, across its [watts]. */
internal data class GuideBlock(val area: Rect, val time: StepTime, val watts: WattRange)

/** The Watts Guide's watts, for the whole ride: every step's band and a margin at each end, wide enough for a label beside a lone band. */
internal fun wattsScale(steps: List<OverlayStep>): ClosedFloatingPointRange<Float> {
    val low = steps.minOf { it.watts.low }
    val high = steps.maxOf { it.watts.high }
    val margin = maxOf((high - low) * SCALE_MARGIN, SCALE_MARGIN_WATTS)
    return low - margin..high + margin
}

/** Where things go on a Watts Guide of [size], whose [scale] stops [edge] short of the chart's sides. */
internal class GuideGeometry(
    private val size: Size,
    private val upwards: Boolean,
    private val scale: ClosedFloatingPointRange<Float>,
    private val edge: Float,
) {
    /** The point [seconds] from now (behind it when negative) at [watts], which stop at the scale's ends. */
    fun at(seconds: Float, watts: Float): Offset {
        val time = (seconds + RECENT_SECONDS) / (RECENT_SECONDS + AHEAD_SECONDS)
        val across = (watts.coerceIn(scale) - scale.start) / (scale.endInclusive - scale.start)
        return if (upwards) {
            Offset(edge + across * (size.width - 2 * edge), size.height * (1 - time))
        } else {
            Offset(size.width * time, size.height - edge - across * (size.height - 2 * edge))
        }
    }

    /** The now line, [width] thick and right across the chart. */
    fun nowLine(width: Float): Rect {
        val now = at(0f, scale.start)
        return if (upwards) {
            Rect(0f, now.y - width / 2, size.width, now.y + width / 2)
        } else {
            Rect(now.x - width / 2, 0f, now.x + width / 2, size.height)
        }
    }

    /** A step's [area] less half of [gap] at each end of its time, so it stands apart from the steps beside it. */
    fun shortened(area: Rect, gap: Float): Rect = if (upwards) {
        Rect(area.left, area.top + gap / 2, area.right, maxOf(area.bottom - gap / 2, area.top + gap / 2))
    } else {
        Rect(area.left + gap / 2, area.top, maxOf(area.right - gap / 2, area.left + gap / 2), area.bottom)
    }

    /** The [steps] in view when [elapsed] seconds have been ridden. */
    fun blocks(steps: List<OverlayStep>, elapsed: Int): List<GuideBlock> = steps.mapNotNull { step ->
        val start = step.startSecond - elapsed
        val end = step.endSecond - elapsed
        if (end <= -RECENT_SECONDS || start >= AHEAD_SECONDS) return@mapNotNull null
        val time = when {
            end <= 0 -> StepTime.Past
            start <= 0 -> StepTime.Current
            else -> StepTime.Upcoming
        }
        val from = at(maxOf(start, -RECENT_SECONDS).toFloat(), step.watts.low.toFloat())
        val to = at(minOf(end, AHEAD_SECONDS).toFloat(), step.watts.high.toFloat())
        GuideBlock(Rect(minOf(from.x, to.x), minOf(from.y, to.y), maxOf(from.x, to.x), maxOf(from.y, to.y)), time, step.watts)
    }

    /**
     * Where [block]'s label of size [label] goes: [gap] off the block's lower
     * side in watts, or its upper side if there is no room, half-way along what
     * is still to come of it. Null for a past step, and where it wouldn't fit
     * whole in the chart and alongside its own block.
     */
    fun labelAt(block: GuideBlock, label: Size, gap: Float): Offset? {
        if (block.time == StepTime.Past) return null
        val now = at(0f, scale.start)
        val area = block.area
        if (upwards) {
            val bottom = minOf(area.bottom, now.y)
            if (bottom - area.top < label.height) return null
            val x = listOf(area.left - gap - label.width, area.right + gap)
                .firstOrNull { it >= 0 && it + label.width <= size.width } ?: return null
            return Offset(x, (area.top + bottom - label.height) / 2)
        }
        val left = maxOf(area.left, now.x)
        if (area.right - left < label.width) return null
        val y = listOf(area.top - gap - label.height, area.bottom + gap)
            .firstOrNull { it >= 0 && it + label.height <= size.height } ?: return null
        return Offset((left + area.right - label.width) / 2, y)
    }

    /** The line through [recentWatts], a second apart and ending now, in runs broken where a second has no value. */
    fun trace(recentWatts: List<Int?>): List<List<Offset>> =
        runsOf(recentWatts) { secondsAgo, watts -> at(-secondsAgo.toFloat(), watts.toFloat()) }
}

/** The points [at] gives [values], the last of which is 0 seconds ago, in runs broken where a second has no value. */
internal fun runsOf(values: List<Int?>, at: (secondsAgo: Int, value: Int) -> Offset): List<List<Offset>> {
    val runs = mutableListOf<MutableList<Offset>>()
    var broken = true
    values.forEachIndexed { index, value ->
        if (value != null) {
            if (broken) runs += mutableListOf<Offset>()
            runs.last() += at(values.lastIndex - index, value)
        }
        broken = value == null
    }
    return runs
}

private const val AHEAD_SECONDS = 120

/** The scale's margin at each end: this much of the steps' range, and never less than this many watts. */
private const val SCALE_MARGIN = 0.25f
private const val SCALE_MARGIN_WATTS = 20f

/** The rider's dot, and the room the scale leaves at the chart's sides so it shows whole at either end. */
private val DOT = 7.dp
private val EDGE = 9.dp

private val STEP_GAP = 2.dp
private val NOW_LINE = 2.dp
private val LABEL_GAP = 5.dp
