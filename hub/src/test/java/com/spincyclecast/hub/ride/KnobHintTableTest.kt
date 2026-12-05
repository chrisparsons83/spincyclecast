package com.spincyclecast.hub.ride

import com.spincyclecast.hub.storage.Sample
import com.spincyclecast.hub.workout.CadenceBand
import com.spincyclecast.hub.workout.WattBand
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class KnobHintTableTest {

    @Test
    fun `no Samples means no knob hint, so steps show watts only`() {
        val table = KnobHintTable.learnedFrom(emptyList())

        assertNull(table.hint(WattBand(160, 170), CadenceBand(80, 90)))
    }

    @Test
    fun `a band's middle becomes the knob between the learned resistances at the cadence inside the band`() {
        val table = learned()

        assertEquals(KnobHint(knob = 33, cadenceRpm = 85), table.hint(WattBand(160, 170), CadenceBand(80, 95)))
    }

    @Test
    fun `the table is a resistance by cadence table, so each cadence row gives its own knob`() {
        val table = KnobHintTable.learnedFrom(
            samples(20, 65.0, 100) + samples(25, 65.0, 120, from = 10) + samples(30, 65.0, 140, from = 20) +
                samples(30, 85.0, 150) + samples(35, 85.0, 175, from = 10) + samples(40, 85.0, 200, from = 20),
        )

        assertEquals(KnobHint(knob = 25, cadenceRpm = 65), table.hint(WattBand(110, 130), CadenceBand(60, 75)))
        assertEquals(KnobHint(knob = 33, cadenceRpm = 85), table.hint(WattBand(160, 170), CadenceBand(80, 95)))
    }

    @Test
    fun `a band outside the learned watts is not guessed`() {
        assertNull(learned().hint(WattBand(300, 320), CadenceBand(80, 95)))
    }

    @Test
    fun `the nearest cadence with enough data in the band is used`() {
        val table = KnobHintTable.learnedFrom(
            samples(30, 80.0, 150) + samples(35, 80.0, 175, from = 10) + samples(40, 80.0, 200, from = 20),
        )

        assertEquals(KnobHint(knob = 33, cadenceRpm = 80), table.hint(WattBand(160, 170), CadenceBand(80, 95)))
    }

    @Test
    fun `Samples with an empty field are ignored`() {
        val onlyEmpty = listOf(
            Sample(1, 0, watts = null, cadenceRpm = 85.0, resistance = 30, heartRateBpm = 120),
            Sample(1, 1, watts = 150, cadenceRpm = null, resistance = 30, heartRateBpm = 120),
            Sample(1, 2, watts = 150, cadenceRpm = 85.0, resistance = null, heartRateBpm = 120),
        )

        assertNull(KnobHintTable.learnedFrom(onlyEmpty).hint(WattBand(160, 170), CadenceBand(80, 95)))
    }

    @Test
    fun `a single wattage is translated at about the current cadence, for an HR cue's watts`() {
        val table = learned()

        assertEquals(38, table.knobFor(watts = 190.0, cadenceRpm = 88.0))
        assertNull(table.knobFor(watts = 300.0, cadenceRpm = 88.0))
    }

    /** Three knobs at 85 rpm: R30 150 W, R35 175 W, R40 200 W, ten Samples each. */
    private fun learned(): KnobHintTable = KnobHintTable.learnedFrom(
        samples(30, 85.0, 150) + samples(35, 85.0, 175, from = 10) + samples(40, 85.0, 200, from = 20),
    )

    @Test
    fun `too few knobs or too few Samples at a knob means no hint yet`() {
        val twoKnobs = KnobHintTable.learnedFrom(samples(30, 85.0, 150) + samples(35, 85.0, 175, from = 10))
        assertNull(twoKnobs.hint(WattBand(160, 170), CadenceBand(80, 95)))

        val thinMiddle = KnobHintTable.learnedFrom(
            samples(30, 85.0, 150) + samples(35, 85.0, 175, seconds = 5, from = 10) + samples(40, 85.0, 200, from = 15),
        )
        assertNull(thinMiddle.hint(WattBand(160, 170), CadenceBand(80, 95)))
    }

    private fun samples(resistance: Int, cadenceRpm: Double, watts: Int, seconds: Int = 10, from: Int = 0): List<Sample> =
        (from until from + seconds).map { Sample(1, it, watts = watts, cadenceRpm = cadenceRpm, resistance = resistance, heartRateBpm = null) }
}
