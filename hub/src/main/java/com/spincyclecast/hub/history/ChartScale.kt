package com.spincyclecast.hub.history

import com.spincyclecast.hub.settings.HrBand

/** A chart's height: the values at its bottom and top, and the round numbers its faint lines are drawn at. */
data class ChartScale(val low: Int, val high: Int, val lines: List<Int>)

/**
 * The watts chart's scale: from 0 to a little above the ride's [peakWatts] or
 * the Workout's [tallestStepWatts], whichever is more; null for none of either.
 */
fun wattsScale(peakWatts: Int?, tallestStepWatts: Int?): ChartScale {
    val highest = maxOf(peakWatts ?: 0, tallestStepWatts ?: 0)
    val high = maxOf(highest + highest / HEADROOM_DIVISOR, LEAST_WATTS_HIGH)
    // The chart's bottom edge already marks 0.
    return chartScale(low = 0, high = high, lowestLine = 1)
}

/**
 * The HR chart's scale: from just below the ride's lowest HR to just above its
 * highest, widened to take in the whole of an Endurance ride's HR [band].
 */
fun heartRateScale(lowestBpm: Int, highestBpm: Int, band: HrBand?): ChartScale {
    val lowest = minOf(lowestBpm, band?.lowBpm ?: lowestBpm)
    val highest = maxOf(highestBpm, band?.highBpm ?: highestBpm)
    val margin = maxOf((highest - lowest) / HEADROOM_DIVISOR, LEAST_BPM_MARGIN)
    return chartScale(low = lowest - margin, high = highest + margin, lowestLine = lowest - margin)
}

/**
 * The scale from [low] to [high] with a line at each multiple, from
 * [lowestLine] up, of the finest round step that draws three or fewer. Where
 * that step draws only one, the top is raised to the next one.
 */
private fun chartScale(low: Int, high: Int, lowestLine: Int): ChartScale {
    val (step, lines) = roundSteps()
        .map { step -> step to ((lowestLine + step - 1) / step * step..high step step).toList() }
        .first { (_, lines) -> lines.size <= MOST_LINES }
    if (lines.size > 1) return ChartScale(low, high, lines)
    val above = lines.single() + step
    return ChartScale(low, above, lines + above)
}

/** 1, 2, 5, then 10, 20, 25, 50 and their tens, hundreds and so on. */
private fun roundSteps(): Sequence<Int> = sequenceOf(1, 2, 5) +
    generateSequence(10) { it * 10 }.flatMap { sequenceOf(it, it * 2, it * 5 / 2, it * 5) }

private const val MOST_LINES = 3

/** The room left above the highest value (and below the lowest HR): a twentieth of the range. */
private const val HEADROOM_DIVISOR = 20
private const val LEAST_BPM_MARGIN = 2

/** The least a watts chart goes up to, so a ride with no pedalling still has a scale. */
private const val LEAST_WATTS_HIGH = 10
