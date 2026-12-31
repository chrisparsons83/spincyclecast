package com.spincyclecast.hub.ride

import com.spincyclecast.hub.settings.HrBand
import com.spincyclecast.hub.storage.Sample
import com.spincyclecast.hub.storage.WorkoutFamily
import com.spincyclecast.hub.workout.CadenceBand
import com.spincyclecast.hub.workout.StepKind
import com.spincyclecast.hub.workout.WattBand
import com.spincyclecast.hub.workout.WorkoutStep
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class CueEngineTest {

    private val cadence = CadenceBand(80, 95)
    private val spin = CadenceBand(60, 70)
    private val steps = listOf(WorkoutStep(0, 600, StepKind.EnduranceBlock, WattBand(190, 210), cadence))
    private val enduranceSteps = listOf(
        WorkoutStep(0, 120, StepKind.WarmUp, WattBand(150, 170), spin),
        WorkoutStep(120, 1500, StepKind.EnduranceBlock, WattBand(190, 210), cadence),
    )

    private fun engine(
        steps: List<WorkoutStep> = this.steps,
        family: WorkoutFamily? = WorkoutFamily.Endurance,
        hints: KnobHintTable = learned(),
    ) = CueEngine(steps, family, HrBand.Default, hints)

    @Test
    fun `cadence is cued before the knob when both are out`() {
        val cue = engine().cue(
            samples(seconds = 10),
            LiveNumbers(watts = 170, cadenceRpm = 75.0, resistance = 35),
            secondsRidden = 10,
        )

        assertEquals(Change.Cadence(Direction.Up, 80), cue?.change)
    }

    @Test
    fun `an Endurance block, an Interval and a Climb cue cadence with the watts in band`() {
        for (kind in listOf(StepKind.EnduranceBlock, StepKind.Interval, StepKind.Climb)) {
            val cue = engine(steps = listOf(WorkoutStep(0, 600, kind, WattBand(190, 210), cadence))).cue(
                samples(seconds = 10),
                LiveNumbers(watts = 200, cadenceRpm = 58.0, resistance = 40),
                secondsRidden = 10,
            )

            assertEquals(Change.Cadence(Direction.Up, 80), cue?.change, "$kind")
        }
    }

    @Test
    fun `in a warm-up or cool-down, watts in band need no change whatever the cadence`() {
        for (kind in listOf(StepKind.WarmUp, StepKind.CoolDown)) {
            for (rpm in listOf(58.0, 85.0)) {
                assertNull(spinChange(kind, watts = 200, cadenceRpm = rpm, resistance = 40), "$kind at $rpm rpm")
            }
        }
    }

    @Test
    fun `in a warm-up or cool-down, watts out of band cue the cadence first when that would bring them back`() {
        for (kind in listOf(StepKind.WarmUp, StepKind.CoolDown)) {
            assertEquals(Change.Cadence(Direction.Up, 60), spinChange(kind, watts = 170, cadenceRpm = 58.0, resistance = 35), "$kind")
            assertEquals(Change.Cadence(Direction.Down, 70), spinChange(kind, watts = 230, cadenceRpm = 80.0, resistance = 45), "$kind")
        }
    }

    @Test
    fun `in a warm-up or cool-down, a cadence cue that would push the watts further out gives way to the knob`() {
        for (kind in listOf(StepKind.WarmUp, StepKind.CoolDown)) {
            assertEquals(Change.Knob(Direction.Down, 40), spinChange(kind, watts = 230, cadenceRpm = 58.0, resistance = 45), "$kind")
            assertEquals(Change.Knob(Direction.Up, 40), spinChange(kind, watts = 170, cadenceRpm = 80.0, resistance = 35), "$kind")
        }
    }

    @Test
    fun `in a warm-up or cool-down with no live watts, the cadence is cued`() {
        for (kind in listOf(StepKind.WarmUp, StepKind.CoolDown)) {
            assertEquals(Change.Cadence(Direction.Up, 60), spinChange(kind, watts = null, cadenceRpm = 58.0, resistance = 40), "$kind")
        }
    }

    @Test
    fun `with cadence in band, the knob is cued to the hinted knob, up and down`() {
        val under = engine().cue(
            samples(seconds = 10),
            LiveNumbers(watts = 170, cadenceRpm = 85.0, resistance = 35),
            secondsRidden = 10,
        )
        assertEquals(Change.Knob(Direction.Up, 40), under?.change)

        val over = engine().cue(
            samples(seconds = 10),
            LiveNumbers(watts = 220, cadenceRpm = 85.0, resistance = 45),
            secondsRidden = 10,
        )
        assertEquals(Change.Knob(Direction.Down, 40), over?.change)
    }

    @Test
    fun `watts inside the band need no change`() {
        val cue = engine().cue(
            samples(seconds = 10),
            LiveNumbers(watts = 200, cadenceRpm = 85.0, resistance = 40),
            secondsRidden = 10,
        )

        assertNull(cue?.change)
    }

    @Test
    fun `with no knob hint learned, a step shows watts only and never guesses a knob`() {
        val cue = engine(hints = KnobHintTable.Empty).cue(
            samples(seconds = 10),
            LiveNumbers(watts = 170, cadenceRpm = 85.0, resistance = 35),
            secondsRidden = 10,
        )

        assertEquals(null, cue?.knobHint)
        assertNull(cue?.change)
    }

    @Test
    fun `the cue carries the step readout, the knob hint and the time in band so far`() {
        // A one-second spike to 250 W lifts the 3-s smoothed watts out of band for three seconds.
        val samples = List(5) { sample(it, watts = 200) } +
            sample(5, watts = 250) +
            List(4) { sample(6 + it, watts = 200) }

        val cue = engine().cue(
            samples,
            LiveNumbers(watts = 200, cadenceRpm = 85.0, resistance = 40),
            secondsRidden = 10,
        )

        assertEquals(StepReadout(StepKind.EnduranceBlock, WattBand(190, 210), secondsLeft = 590), cue?.readout)
        assertEquals(KnobHint(knob = 40, cadenceRpm = 85), cue?.knobHint)
        assertEquals(7, cue?.secondsInBand)
    }

    @Test
    fun `no HR cue before minute 10 of the ride, and the knob cue works until then`() {
        fun cueAt(secondsRidden: Int) = engine(enduranceSteps).cue(
            samples(seconds = secondsRidden, idealWatts = 170, heartRateBpm = 110),
            LiveNumbers(watts = 170, cadenceRpm = 85.0, resistance = 35),
            secondsRidden = secondsRidden,
        )?.change

        assertEquals(Change.Knob(Direction.Up, 40), cueAt(599), "9:59")
        assertEquals(Change.HeartRate(Direction.Up, wattsDelta = 15, knobSteps = 3), cueAt(600), "10:00")
    }

    @Test
    fun `an HR cue is visible briefly and no new HR cue is shown for 90 seconds`() {
        fun cueAt(secondsRidden: Int) = engine(enduranceSteps).cue(
            samples(seconds = secondsRidden, idealWatts = 200, heartRateBpm = 150),
            LiveNumbers(watts = 200, cadenceRpm = 85.0, resistance = 40),
            secondsRidden = secondsRidden,
        )?.change

        assertEquals(Change.HeartRate(Direction.Down, 15, 3), cueAt(600), "the first cue at 10:00")
        assertEquals(Change.HeartRate(Direction.Down, 15, 3), cueAt(614), "it stays up for 15 s")
        assertNull(cueAt(615), "it goes away")
        assertNull(cueAt(660), "and is not repeated during the lockout")
        assertNull(cueAt(689), "89 s after the cue, still locked")
        assertEquals(Change.HeartRate(Direction.Down, 15, 3), cueAt(690), "90 s after the cue, a reminder")
    }

    @Test
    fun `an HR cue goes away as soon as smoothed HR is back inside the band`() {
        // HR is high until minute 10, then settles into the band; the cue
        // fired then must not linger over the rest of its 15 s.
        val samples = List(600) { sample(it, heartRateBpm = 150) } +
            List(12) { sample(600 + it, heartRateBpm = 125) }

        val change = engine(enduranceSteps).cue(
            samples,
            LiveNumbers(watts = 200, cadenceRpm = 85.0, resistance = 40),
            secondsRidden = 612,
        )?.change

        assertNull(change, "HR is back in band, so neither the HR cue nor a stale step cue is right")
    }

    @Test
    fun `HR high never cues up against drift, even when the watts are under the band`() {
        val change = engine(enduranceSteps).cue(
            samples(seconds = 660, idealWatts = 170, heartRateBpm = 150),
            LiveNumbers(watts = 170, cadenceRpm = 85.0, resistance = 35),
            secondsRidden = 660,
        )?.change

        assertNull(change, "the watt band would say knob up, but HR wins")
    }

    @Test
    fun `once HR is back in band after easing off, the watt band never cues the knob back up`() {
        // HR drifted high and the rider eased off under the band; HR has settled back inside.
        val samples = List(600) { sample(it, watts = 200, heartRateBpm = 150) } +
            List(120) { sample(600 + it, watts = 170, resistance = 35, heartRateBpm = 125) }

        val change = engine(enduranceSteps).cue(
            samples,
            LiveNumbers(watts = 170, cadenceRpm = 85.0, resistance = 35),
            secondsRidden = 720,
        )?.change

        assertNull(change, "the watt band would say knob up, but that is cueing up against drift")
    }

    @Test
    fun `while HR drives the block, the watt band never cues the knob down either`() {
        val change = engine(enduranceSteps).cue(
            samples(seconds = 720, idealWatts = 230, heartRateBpm = 125),
            LiveNumbers(watts = 230, cadenceRpm = 85.0, resistance = 45),
            secondsRidden = 720,
        )?.change

        assertNull(change, "HR is in band, so HR wins over watts above the band")
    }

    @Test
    fun `cadence is still cued while HR is out of band between HR cues`() {
        val change = engine(enduranceSteps).cue(
            samples(seconds = 660, idealWatts = 200, heartRateBpm = 150),
            LiveNumbers(watts = 200, cadenceRpm = 70.0, resistance = 40),
            secondsRidden = 660,
        )?.change

        assertEquals(Change.Cadence(Direction.Up, 80), change, "the HR cue has gone; cadence is still the family's feel")
    }

    @Test
    fun `HR low cues a push with knob steps, and HR in band leaves the step cues alone`() {
        val low = engine(enduranceSteps).cue(
            samples(seconds = 600, idealWatts = 170, heartRateBpm = 110),
            LiveNumbers(watts = 170, cadenceRpm = 85.0, resistance = 35),
            secondsRidden = 600,
        )
        assertEquals(Change.HeartRate(Direction.Up, wattsDelta = 15, knobSteps = 3), low?.change)

        val inBand = engine(enduranceSteps).cue(
            samples(seconds = 600, idealWatts = 170, heartRateBpm = 125),
            LiveNumbers(watts = 170, cadenceRpm = 75.0, resistance = 35),
            secondsRidden = 600,
        )
        assertEquals(Change.Cadence(Direction.Up, 80), inBand?.change)
    }

    @Test
    fun `a ride without the HR Strap runs on watts and the step cues`() {
        val cue = engine(enduranceSteps).cue(
            samples(seconds = 600, idealWatts = 170, heartRateBpm = null),
            LiveNumbers(watts = 170, cadenceRpm = 85.0, resistance = 35),
            secondsRidden = 600,
        )

        assertEquals(Change.Knob(Direction.Up, 40), cue?.change)
    }

    @Test
    fun `outside Endurance, HR never drives the targets`() {
        val climbs = listOf(WorkoutStep(0, 900, StepKind.Climb, WattBand(190, 210), cadence))
        val cue = engine(steps = climbs, family = WorkoutFamily.Hills).cue(
            samples(seconds = 600, idealWatts = 170, heartRateBpm = 160),
            LiveNumbers(watts = 170, cadenceRpm = 85.0, resistance = 35),
            secondsRidden = 600,
        )

        assertEquals(Change.Knob(Direction.Up, 40), cue?.change)
    }

    @Test
    fun `an Interval's Cadence Band is what makes its watts at the knob, and nothing is cued inside both`() {
        val cue = matched(shortInterval, watts = 187, cadenceRpm = 103.0)

        assertEquals(CadenceBand(99, 106), cue.cadenceBand)
        assertNull(cue.change)
    }

    @Test
    fun `with watts out of band, a matched step cues the cadence back to the near edge of its Cadence Band`() {
        assertEquals(Change.Cadence(Direction.Up, 99), matched(shortInterval, watts = 160, cadenceRpm = 96.0).change)
        assertEquals(Change.Cadence(Direction.Down, 106), matched(shortInterval, watts = 210, cadenceRpm = 108.0).change)
    }

    @Test
    fun `a matched step cues no cadence that would push the watts further out, nor any while they are in band`() {
        assertNull(matched(shortInterval, watts = 160, cadenceRpm = 108.0).change, "under the watts, over the cadence")
        assertNull(matched(shortInterval, watts = 210, cadenceRpm = 96.0).change, "over the watts, under the cadence")
        assertNull(matched(shortInterval, watts = 187, cadenceRpm = 96.0).change, "watts in band")
        assertNull(matched(shortInterval, watts = 160, cadenceRpm = 103.0).change, "cadence in band")
    }

    @Test
    fun `a matched step judges the 3-second average watts the overlay shows, not the latest second's`() {
        val under = matched(shortInterval, watts = 170, cadenceRpm = 96.0, ridden = listOf(163, 162, 170))
        assertEquals(Change.Cadence(Direction.Up, 99), under.change, "165 W on average, though this second's 170 W are in band")

        val inBand = matched(shortInterval, watts = 165, cadenceRpm = 96.0, ridden = listOf(170, 172, 165))
        assertNull(inBand.change, "169 W on average, though this second's 165 W are not in band")
    }

    @Test
    fun `with no live watts, a matched step judges the cadence against its Cadence Band alone`() {
        assertEquals(Change.Cadence(Direction.Up, 99), matched(shortInterval, watts = null, cadenceRpm = 96.0).change)
        assertEquals(Change.Cadence(Direction.Down, 106), matched(shortInterval, watts = null, cadenceRpm = 108.0).change)
    }

    @Test
    fun `a Recovery is matched too, so the mid 70s are in band`() {
        val cue = matched(WorkoutStep(0, 600, StepKind.Recovery, WattBand(104, 124), cadence), watts = 112, cadenceRpm = 74.0)

        assertEquals(CadenceBand(70, 79), cue.cadenceBand)
        assertNull(cue.change)
    }

    @Test
    fun `every step of Intervals and Variance, and of Hills but the climbs, is matched to the knob`() {
        val matchedKinds = mapOf(
            WorkoutFamily.Intervals to listOf(StepKind.WarmUp, StepKind.Interval, StepKind.Recovery, StepKind.SteadyBlock, StepKind.CoolDown),
            WorkoutFamily.Variance to listOf(StepKind.WarmUp, StepKind.Under, StepKind.Over, StepKind.Recovery, StepKind.CoolDown),
            WorkoutFamily.Hills to listOf(StepKind.WarmUp, StepKind.Recovery, StepKind.SteadyBlock, StepKind.CoolDown),
        )
        for ((family, kinds) in matchedKinds) {
            for (kind in kinds) {
                val cue = matched(WorkoutStep(0, 600, kind, WattBand(104, 124), cadence), watts = 90, cadenceRpm = 60.0, family = family)

                assertEquals(CadenceBand(70, 79), cue.cadenceBand, "$family $kind")
                assertEquals(Change.Cadence(Direction.Up, 70), cue.change, "$family $kind")
            }
        }
    }

    @Test
    fun `a Hills climb keeps its fixed band, knob hint and knob cue`() {
        val climb = WorkoutStep(0, 600, StepKind.Climb, WattBand(190, 210), cadence)

        val cue = engine(steps = listOf(climb), family = WorkoutFamily.Hills).cue(
            samples(seconds = 10),
            LiveNumbers(watts = 170, cadenceRpm = 85.0, resistance = 35),
            secondsRidden = 10,
        )

        assertNull(cue?.cadenceBand)
        assertEquals(KnobHint(knob = 40, cadenceRpm = 85), cue?.knobHint)
        assertEquals(Change.Knob(Direction.Up, 40), cue?.change)
    }

    @Test
    fun `a matched step never hints or cues a knob, even when the Samples would support one`() {
        val step = WorkoutStep(0, 600, StepKind.Interval, WattBand(190, 210), cadence)

        val cue = engine(steps = listOf(step), family = WorkoutFamily.Intervals).cue(
            samples(seconds = 10),
            LiveNumbers(watts = 170, cadenceRpm = 85.0, resistance = 35),
            secondsRidden = 10,
        )

        assertNull(cue?.knobHint)
        assertNull(cue?.change)
    }

    @Test
    fun `at a knob with no learned curve, or with no knob value, there is no Cadence Band until a learned knob`() {
        for (knob in listOf(36, null)) {
            val cue = matched(shortInterval, watts = 160, cadenceRpm = 96.0, resistance = knob)

            assertNull(cue.cadenceBand, "knob $knob")
            assertNull(cue.change, "knob $knob")
        }
        assertEquals(CadenceBand(99, 106), matched(shortInterval, watts = 160, cadenceRpm = 96.0, resistance = 32).cadenceBand)
    }

    private val shortInterval = WorkoutStep(0, 600, StepKind.Interval, WattBand(169, 202), CadenceBand(90, 105))

    /** The cue in a matched [step] ridden with the measured curve at knob 32. */
    private fun matched(
        step: WorkoutStep,
        watts: Int?,
        cadenceRpm: Double,
        resistance: Int? = 32,
        family: WorkoutFamily = WorkoutFamily.Intervals,
        /** The watts of each second ridden so far: by default, all at [watts]. */
        ridden: List<Int?> = List(10) { watts },
    ): StepCue = CueEngine(listOf(step), family, HrBand.Default, KnobHintTable.Empty, CadenceCurves.learnedFrom(measuredSamples())).cue(
        ridden.mapIndexed { second, rode -> sample(second, watts = rode) },
        LiveNumbers(watts = watts, cadenceRpm = cadenceRpm, resistance = resistance),
        secondsRidden = 10,
    )!!

    /** The cue in a [kind] step of 190–210 W at 60–70 rpm, with a knob hint of 40. */
    private fun spinChange(kind: StepKind, watts: Int?, cadenceRpm: Double, resistance: Int): Change? =
        engine(steps = listOf(WorkoutStep(0, 600, kind, WattBand(190, 210), spin)), hints = learned(cadenceRpm = 65.0)).cue(
            samples(seconds = 10),
            LiveNumbers(watts = watts, cadenceRpm = cadenceRpm, resistance = resistance),
            secondsRidden = 10,
        )?.change

    /** R30 150 W, R35 175 W, R40 200 W at [cadenceRpm], ten Samples each. */
    private fun learned(cadenceRpm: Double = 85.0): KnobHintTable = KnobHintTable.learnedFrom(
        List(10) { sample(it, watts = 150, cadenceRpm = cadenceRpm, resistance = 30) } +
            List(10) { sample(10 + it, watts = 175, cadenceRpm = cadenceRpm, resistance = 35) } +
            List(10) { sample(20 + it, watts = 200, cadenceRpm = cadenceRpm, resistance = 40) },
    )

    /**
     * [seconds] Samples, all at 85 rpm and knob 40 unless told otherwise. The
     * sim rides a steady wattage; a test that changes it builds its own list.
     */
    private fun samples(
        seconds: Int,
        idealWatts: Int = 200,
        heartRateBpm: Int? = null,
    ): List<Sample> = List(seconds) { sample(it, watts = idealWatts, heartRateBpm = heartRateBpm) }

    private fun sample(
        second: Int,
        watts: Int? = 200,
        cadenceRpm: Double? = 85.0,
        resistance: Int? = 40,
        heartRateBpm: Int? = null,
    ) = Sample(1, second, watts = watts, cadenceRpm = cadenceRpm, resistance = resistance, heartRateBpm = heartRateBpm)
}
