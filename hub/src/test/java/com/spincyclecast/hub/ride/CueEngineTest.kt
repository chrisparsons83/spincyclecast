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
    private val steps = listOf(WorkoutStep(0, 600, StepKind.EnduranceBlock, WattBand(190, 210), cadence))
    private val enduranceSteps = listOf(
        WorkoutStep(0, 360, StepKind.WarmUp, WattBand(150, 170), cadence),
        WorkoutStep(360, 1500, StepKind.EnduranceBlock, WattBand(190, 210), cadence),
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
    fun `no HR cue during the warm-up, and the first three minutes of the Endurance block are silent too`() {
        val warmUp = WorkoutStep(0, 360, StepKind.WarmUp, WattBand(150, 170), cadence)
        val block = WorkoutStep(360, 1500, StepKind.EnduranceBlock, WattBand(190, 210), cadence)
        val steps = listOf(warmUp, block)
        val highHr = 150

        val duringWarmUp = engine(steps).cue(
            samples(seconds = 300, idealWatts = 140, heartRateBpm = highHr),
            LiveNumbers(watts = 140, cadenceRpm = 85.0, resistance = 30),
            secondsRidden = 300,
        )
        assertIs<Change.Knob>(duringWarmUp?.change, "the step cue is not replaced by an HR cue in the warm-up")

        val justBefore = engine(steps).cue(
            samples(seconds = 539, idealWatts = 170, heartRateBpm = highHr),
            LiveNumbers(watts = 170, cadenceRpm = 85.0, resistance = 30),
            secondsRidden = 539,
        )
        assertIs<Change.Knob>(justBefore?.change, "3 minutes after the warm-up, HR still does not cue")

        val justAfter = engine(steps).cue(
            samples(seconds = 541, idealWatts = 170, heartRateBpm = highHr),
            LiveNumbers(watts = 170, cadenceRpm = 85.0, resistance = 30),
            secondsRidden = 541,
        )
        assertEquals(Change.HeartRate(Direction.Down, wattsDelta = 15, knobSteps = 3), justAfter?.change)
    }

    @Test
    fun `an HR cue is visible briefly and no new HR cue is shown for 90 seconds`() {
        fun cueAt(secondsRidden: Int) = engine(enduranceSteps).cue(
            samples(seconds = secondsRidden, idealWatts = 200, heartRateBpm = 150),
            LiveNumbers(watts = 200, cadenceRpm = 85.0, resistance = 40),
            secondsRidden = secondsRidden,
        )?.change

        assertEquals(Change.HeartRate(Direction.Down, 15, 3), cueAt(541), "the first cue at 9:00")
        assertEquals(Change.HeartRate(Direction.Down, 15, 3), cueAt(555), "it stays up for 15 s")
        assertNull(cueAt(556), "it goes away")
        assertNull(cueAt(600), "and is not repeated during the lockout")
        assertNull(cueAt(630), "89 s after the cue, still locked")
        assertEquals(Change.HeartRate(Direction.Down, 15, 3), cueAt(631), "90 s after the cue, a reminder")
    }

    @Test
    fun `an HR cue goes away as soon as smoothed HR is back inside the band`() {
        // HR is high until second 540, then settles into the band; the cue
        // fired at 540 must not linger over the next 15 s.
        val samples = List(541) { sample(it, heartRateBpm = 150) } +
            List(20) { sample(541 + it, heartRateBpm = 125) }

        val change = engine(enduranceSteps).cue(
            samples,
            LiveNumbers(watts = 200, cadenceRpm = 85.0, resistance = 40),
            secondsRidden = 561,
        )?.change

        assertNull(change, "HR is back in band, so neither the HR cue nor a stale step cue is right")
    }

    @Test
    fun `HR high never cues up against drift, even when the watts are under the band`() {
        val change = engine(enduranceSteps).cue(
            samples(seconds = 600, idealWatts = 170, heartRateBpm = 150),
            LiveNumbers(watts = 170, cadenceRpm = 85.0, resistance = 35),
            secondsRidden = 600,
        )?.change

        assertNull(change, "the watt band would say knob up, but HR wins")
    }

    @Test
    fun `once HR is back in band after easing off, the watt band never cues the knob back up`() {
        // HR drifted high and the rider eased off under the band; HR has settled back inside.
        val samples = List(541) { sample(it, watts = 200, heartRateBpm = 150) } +
            List(120) { sample(541 + it, watts = 170, resistance = 35, heartRateBpm = 125) }

        val change = engine(enduranceSteps).cue(
            samples,
            LiveNumbers(watts = 170, cadenceRpm = 85.0, resistance = 35),
            secondsRidden = 661,
        )?.change

        assertNull(change, "the watt band would say knob up, but that is cueing up against drift")
    }

    @Test
    fun `while HR drives the block, the watt band never cues the knob down either`() {
        val change = engine(enduranceSteps).cue(
            samples(seconds = 661, idealWatts = 230, heartRateBpm = 125),
            LiveNumbers(watts = 230, cadenceRpm = 85.0, resistance = 45),
            secondsRidden = 661,
        )?.change

        assertNull(change, "HR is in band, so HR wins over watts above the band")
    }

    @Test
    fun `cadence is still cued while HR is out of band between HR cues`() {
        val change = engine(enduranceSteps).cue(
            samples(seconds = 600, idealWatts = 200, heartRateBpm = 150),
            LiveNumbers(watts = 200, cadenceRpm = 70.0, resistance = 40),
            secondsRidden = 600,
        )?.change

        assertEquals(Change.Cadence(Direction.Up, 80), change, "the HR cue has gone; cadence is still the family's feel")
    }

    @Test
    fun `HR low cues a push with knob steps, and HR in band leaves the step cues alone`() {
        val low = engine(enduranceSteps).cue(
            samples(seconds = 541, idealWatts = 170, heartRateBpm = 110),
            LiveNumbers(watts = 170, cadenceRpm = 85.0, resistance = 35),
            secondsRidden = 541,
        )
        assertEquals(Change.HeartRate(Direction.Up, wattsDelta = 15, knobSteps = 3), low?.change)

        val inBand = engine(enduranceSteps).cue(
            samples(seconds = 541, idealWatts = 170, heartRateBpm = 125),
            LiveNumbers(watts = 170, cadenceRpm = 75.0, resistance = 35),
            secondsRidden = 541,
        )
        assertEquals(Change.Cadence(Direction.Up, 80), inBand?.change)
    }

    @Test
    fun `a ride without the HR Strap runs on watts and the step cues`() {
        val cue = engine(enduranceSteps).cue(
            samples(seconds = 541, idealWatts = 170, heartRateBpm = null),
            LiveNumbers(watts = 170, cadenceRpm = 85.0, resistance = 35),
            secondsRidden = 541,
        )

        assertEquals(Change.Knob(Direction.Up, 40), cue?.change)
    }

    @Test
    fun `outside Endurance, HR never drives the targets`() {
        val intervals = listOf(WorkoutStep(0, 600, StepKind.Interval, WattBand(190, 210), cadence))
        val cue = engine(steps = intervals, family = WorkoutFamily.Intervals).cue(
            samples(seconds = 541, idealWatts = 170, heartRateBpm = 160),
            LiveNumbers(watts = 170, cadenceRpm = 85.0, resistance = 35),
            secondsRidden = 541,
        )

        assertEquals(Change.Knob(Direction.Up, 40), cue?.change)
    }

    /** R30 150 W, R35 175 W, R40 200 W at 85 rpm, ten Samples each. */
    private fun learned(): KnobHintTable = KnobHintTable.learnedFrom(
        List(10) { sample(it, watts = 150, cadenceRpm = 85.0, resistance = 30) } +
            List(10) { sample(10 + it, watts = 175, cadenceRpm = 85.0, resistance = 35) } +
            List(10) { sample(20 + it, watts = 200, cadenceRpm = 85.0, resistance = 40) },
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
