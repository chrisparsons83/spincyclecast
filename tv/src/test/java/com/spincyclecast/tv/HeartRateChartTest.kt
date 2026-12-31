package com.spincyclecast.tv

import com.spincyclecast.shared.BpmBand
import kotlin.test.Test
import kotlin.test.assertEquals

/** The heart rate chart's scale. */
class HeartRateChartTest {

    @Test
    fun `an Endurance ride's scale is 10 bpm either side of its Endurance HR band, whatever the heart rate`() {
        assertEquals(110f..140f, heartRateScale(listOf(90, 171), BpmBand(120, 130)))
        assertEquals(110f..140f, heartRateScale(emptyList(), BpmBand(120, 130)))
    }

    @Test
    fun `with no band the scale fits the line, and a beat or two is a small part of it`() {
        assertEquals(114f..144f, heartRateScale(listOf(128, null, 130, 129), band = null))
        assertEquals(97f..163f, heartRateScale(listOf(100, 160), band = null))
        assertEquals(null, heartRateScale(listOf(null, null), band = null))
    }
}
