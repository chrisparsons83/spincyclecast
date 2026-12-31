package com.spincyclecast.tv

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp
import com.spincyclecast.design.Palette
import com.spincyclecast.shared.BpmBand
import com.spincyclecast.shared.HubMessage
import com.spincyclecast.shared.RECENT_SECONDS

/**
 * The heart rate over the last 30 seconds, time running right, then a gap to
 * the right of now. An Endurance ride's Endurance HR band lies behind it and
 * runs on through the gap. The dot marks now, and goes with the heart rate.
 */
@Composable
internal fun HeartRateChart(frame: HubMessage.OverlayFrame, onSolidFill: Boolean, modifier: Modifier = Modifier) {
    val ink = LocalInk.current
    Canvas(modifier) {
        val band = frame.enduranceHrBand
        val scale = heartRateScale(frame.recentHeartRates, band) ?: return@Canvas
        val edge = 2.dp.toPx()
        fun y(bpm: Float): Float {
            val up = (bpm.coerceIn(scale) - scale.start) / (scale.endInclusive - scale.start)
            return size.height - edge - up * (size.height - 2 * edge)
        }
        fun x(secondsAgo: Int) = size.width * (RECENT_SECONDS - secondsAgo) / (RECENT_SECONDS + GAP_SECONDS)

        band?.let {
            val top = y(it.high.toFloat())
            drawRect(ink.copy(alpha = 0.24f), Offset(0f, top), Size(size.width, y(it.low.toFloat()) - top))
        }
        val color = if (onSolidFill) ink else Palette.HeartRate
        drawTrace(runsOf(frame.recentHeartRates) { ago, bpm -> Offset(x(ago), y(bpm.toFloat())) }, color, 2.5.dp.toPx())
        val now = frame.recentHeartRates.lastOrNull()?.takeIf { frame.heartRateBpm != null }
        if (now != null) drawCircle(ink, 4.dp.toPx(), Offset(x(0), y(now.toFloat())))
    }
}

/**
 * The chart's bpm from bottom to top: [band] and [BAND_MARGIN_BPM] each side of
 * it, or with no band [recent] in the middle of at least [MIN_RANGE_BPM], so a
 * beat or two stays a small move. Null with neither.
 */
internal fun heartRateScale(recent: List<Int?>, band: BpmBand?): ClosedFloatingPointRange<Float>? {
    if (band != null) return band.low - BAND_MARGIN_BPM..band.high + BAND_MARGIN_BPM
    val known = recent.filterNotNull()
    if (known.isEmpty()) return null
    val middle = (known.min() + known.max()) / 2f
    val reach = maxOf(MIN_RANGE_BPM, known.max() - known.min() + LINE_MARGIN_BPM) / 2f
    return middle - reach..middle + reach
}

private const val GAP_SECONDS = 10
private const val BAND_MARGIN_BPM = 10f
private const val MIN_RANGE_BPM = 30
private const val LINE_MARGIN_BPM = 6
