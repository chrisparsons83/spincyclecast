package com.spincyclecast.hub.history

import com.spincyclecast.hub.settings.HrBand
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The range and round-number lines of the ride's watts and HR charts. */
class ChartScaleTest {

    private fun assertDrawable(scale: ChartScale) {
        assertTrue(scale.lines.size in 2..3, "two or three lines: $scale")
        assertTrue(scale.lines.all { it in scale.low..scale.high }, "every line is on the chart: $scale")
        assertEquals(scale.lines.sorted().distinct(), scale.lines)
    }

    @Test
    fun `the watts scale starts at zero, with lines at round numbers above it`() {
        val scale = wattsScale(peakWatts = 163, tallestStepWatts = null)

        assertEquals(0, scale.low)
        assertTrue(scale.high >= 163)
        assertEquals(listOf(50, 100, 150), scale.lines)
    }

    @Test
    fun `the watts scale fits the tallest step as well as the peak`() {
        val scale = wattsScale(peakWatts = 163, tallestStepWatts = 310)

        assertTrue(scale.high >= 310)
        assertEquals(listOf(100, 200, 300), scale.lines)
    }

    @Test
    fun `the HR scale runs from just below the lowest HR to just above the highest`() {
        val scale = heartRateScale(lowestBpm = 98, highestBpm = 136, band = null)

        assertTrue(scale.low in 90 until 98, "just below: $scale")
        assertTrue(scale.high in 137..145, "just above: $scale")
        assertEquals(listOf(100, 120), scale.lines)
    }

    @Test
    fun `the HR scale widens to include the whole Endurance HR band`() {
        val below = heartRateScale(lowestBpm = 90, highestBpm = 110, band = HrBand(120, 130))
        val above = heartRateScale(lowestBpm = 140, highestBpm = 160, band = HrBand(120, 130))

        assertTrue(below.low < 90 && below.high > 130, "$below")
        assertTrue(above.low < 120 && above.high > 160, "$above")
        assertDrawable(below)
        assertDrawable(above)
    }

    @Test
    fun `a flat line sits inside the chart, between lines`() {
        val heartRate = heartRateScale(lowestBpm = 125, highestBpm = 125, band = null)

        assertTrue(heartRate.low < 125 && heartRate.high > 125, "$heartRate")
        assertEquals(listOf(124, 126), heartRate.lines)
        assertEquals(listOf(50, 100), wattsScale(peakWatts = 130, tallestStepWatts = null).lines)
    }

    @Test
    fun `a very short ride, even one that never turned the pedals, still has a scale`() {
        val still = wattsScale(peakWatts = 0, tallestStepWatts = null)

        assertEquals(ChartScale(low = 0, high = 10, lines = listOf(5, 10)), still)
        assertDrawable(wattsScale(peakWatts = 3, tallestStepWatts = null))
        assertDrawable(heartRateScale(lowestBpm = 92, highestBpm = 93, band = null))
    }

    @Test
    fun `any watts and any HR range get two or three lines`() {
        for (watts in 0..2500) assertDrawable(wattsScale(peakWatts = watts, tallestStepWatts = null))
        for (lowest in 30..220) {
            for (highest in lowest..230) assertDrawable(heartRateScale(lowest, highest, band = null))
        }
    }
}
