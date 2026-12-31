package com.spincyclecast.hub.ride

import com.spincyclecast.hub.storage.Sample
import com.spincyclecast.hub.workout.CadenceBand
import com.spincyclecast.hub.workout.WattBand
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CadenceCurvesTest {

    private val measured = CadenceCurves.learnedFrom(measuredSamples())

    @Test
    fun `the measured curve gives each step's watts the cadence that makes them`() {
        fun bandFor(low: Int, high: Int) = measured.band(WattBand(low, high), knob = 32)

        assertEquals(CadenceBand(99, 106), bandFor(169, 202), "Short Intervals")
        assertEquals(CadenceBand(97, 105), bandFor(163, 195), "Classic Intervals")
        assertEquals(CadenceBand(94, 104), bandFor(156, 189), "Long Intervals")
        assertEquals(CadenceBand(86, 92), bandFor(137, 150), "Variance under")
        assertEquals(CadenceBand(97, 104), bandFor(163, 189), "Variance over")
        assertEquals(CadenceBand(70, 79), bandFor(104, 124), "Recovery")
        assertEquals(CadenceBand(79, 86), bandFor(124, 137), "Steady")
    }

    @Test
    fun `watts just past the fastest riding get a band by extending the curve's trend`() {
        // Short Intervals at 135 W Steady Watts asks for more than the 205 W ridden at 107 rpm.
        val band = assertNotNull(measured.band(WattBand(176, 209), knob = 32))

        assertEquals(101, band.lowRpm)
        assertTrue(band.highRpm in 108..112, "209 W is a little past 107 rpm, not ${band.highRpm}")
    }

    @Test
    fun `the curve reaches at most 5 rpm beyond the trusted cadences at either end`() {
        // 5 W for each rpm from 80 to 90.
        val curves = CadenceCurves.learnedFrom(measuredSamples(curve = mapOf(80 to 100.0, 90 to 150.0)))

        assertEquals(CadenceBand(75, 95), curves.band(WattBand(75, 175), knob = 32))
        assertNull(curves.band(WattBand(70, 175), knob = 32), "70 W is 6 rpm below the slowest riding")
        assertNull(curves.band(WattBand(75, 180), knob = 32), "180 W is 6 rpm past the fastest riding")
    }

    @Test
    fun `each knob has its own curve, and a knob never ridden has none`() {
        val curves = CadenceCurves.learnedFrom(
            measuredSamples() + measuredSamples(rideId = 2, knob = 40, curve = mapOf(60 to 100.0, 80 to 200.0)),
        )

        assertEquals(CadenceBand(70, 74), curves.band(WattBand(150, 170), knob = 40))
        assertNull(curves.band(WattBand(150, 170), knob = 33))
        assertNull(CadenceCurves.Empty.band(WattBand(150, 170), knob = 32))
    }

    @Test
    fun `a cadence is trusted once it has 5 steady Samples`() {
        val curve = steadySamples(80, 100.0) + steadySamples(90, 150.0, from = 100)
        val thin = curve + steadySamples(100, 300.0, from = 200, steadySeconds = 4)
        val trusted = curve + steadySamples(100, 300.0, from = 200, steadySeconds = 5)

        // With 100 rpm trusted, 200 W is found between 90 and 100 rpm; without it, it is out of reach.
        assertNull(CadenceCurves.learnedFrom(thin).band(WattBand(125, 200), knob = 32))
        assertEquals(CadenceBand(85, 93), CadenceCurves.learnedFrom(trusted).band(WattBand(125, 200), knob = 32))
    }

    @Test
    fun `Samples taken while the cadence is changing quickly don't shift the curve`() {
        // Watts lag cadence: 40 s of swinging between 80 and 90 rpm, with watts that belong to neither.
        val swinging = List(40) { second ->
            Sample(1, 10_000 + second, watts = 300, cadenceRpm = if (second % 2 == 0) 80.0 else 90.0, resistance = 32, heartRateBpm = null)
        }
        // A sprint up, 3 rpm a second.
        val rising = List(20) { second ->
            Sample(1, 20_000 + second, watts = 60, cadenceRpm = 60.0 + 3 * second, resistance = 32, heartRateBpm = null)
        }

        val curves = CadenceCurves.learnedFrom(measuredSamples() + swinging + rising)

        assertEquals(CadenceBand(99, 106), curves.band(WattBand(169, 202), knob = 32))
        assertEquals(CadenceBand(70, 79), curves.band(WattBand(104, 124), knob = 32))
    }

    @Test
    fun `steady riding needs 5 consecutive seconds of one ride`() {
        val anchor = steadySamples(90, 150.0, rideId = 9)
        fun at80(rideId: Long, second: Int) = Sample(rideId, second, watts = 100, cadenceRpm = 80.0, resistance = 32, heartRateBpm = null)
        fun band(samples: List<Sample>) = CadenceCurves.learnedFrom(anchor + samples).band(WattBand(100, 150), knob = 32)

        assertEquals(CadenceBand(80, 90), band(List(12) { at80(1, it) }), "8 steady seconds are enough to trust 80 rpm")
        assertNull(band((0..11).filter { it != 4 && it != 9 }.map { at80(1, it) }), "gaps break the run")
        assertNull(band((0..11).map { at80(if (it < 4) 1 else 2, it) }), "a run doesn't carry over to another ride")
    }

    @Test
    fun `the curve never falls as the cadence rises`() {
        // 82 rpm read lower than 81 rpm: the two are levelled at 120 W.
        val curves = CadenceCurves.learnedFrom(measuredSamples(curve = mapOf(80 to 100.0, 81 to 130.0, 82 to 110.0, 90 to 150.0)))

        assertEquals(CadenceBand(83, 90), curves.band(WattBand(125, 150), knob = 32))
    }
}
