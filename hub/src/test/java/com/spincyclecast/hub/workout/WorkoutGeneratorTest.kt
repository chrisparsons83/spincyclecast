package com.spincyclecast.hub.workout

import com.spincyclecast.hub.storage.WorkoutFamily
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class WorkoutGeneratorTest {

    private val endurance = CadenceBand(80, 95)

    @Test
    fun `a 60-minute Endurance Workout warms up for 8 minutes, holds one block at 95 to 105 percent and cools down for 5`() {
        assertEquals(
            listOf(
                WorkoutStep(0, 180, StepKind.WarmUp, WattBand(110, 130), endurance),
                WorkoutStep(180, 360, StepKind.WarmUp, WattBand(130, 150), endurance),
                WorkoutStep(360, 480, StepKind.WarmUp, WattBand(160, 180), endurance),
                WorkoutStep(480, 3300, StepKind.EnduranceBlock, WattBand(190, 210), endurance),
                WorkoutStep(3300, 3600, StepKind.CoolDown, WattBand(110, 130), endurance),
            ),
            generateWorkout(WorkoutFamily.Endurance, shape = null, lengthMinutes = 60, steadyWatts = 200, nudgeWatts = 0),
        )
    }

    @Test
    fun `a ride of 35 minutes or less warms up for 6 minutes in three 2-minute steps`() {
        assertEquals(
            listOf(
                WorkoutStep(0, 120, StepKind.WarmUp, WattBand(110, 130), endurance),
                WorkoutStep(120, 240, StepKind.WarmUp, WattBand(130, 150), endurance),
                WorkoutStep(240, 360, StepKind.WarmUp, WattBand(160, 180), endurance),
                WorkoutStep(360, 1500, StepKind.EnduranceBlock, WattBand(190, 210), endurance),
                WorkoutStep(1500, 1800, StepKind.CoolDown, WattBand(110, 130), endurance),
            ),
            generateWorkout(WorkoutFamily.Endurance, shape = null, lengthMinutes = 30, steadyWatts = 200, nudgeWatts = 0),
        )
        assertEquals(360, warmUpSeconds(generateWorkout(WorkoutFamily.Endurance, shape = null, 35, 200, 0)))
        assertEquals(480, warmUpSeconds(generateWorkout(WorkoutFamily.Endurance, shape = null, 40, 200, 0)))
    }

    @Test
    fun `the nudge scales every step from the nudged Steady Watts`() {
        val steps = generateWorkout(WorkoutFamily.Endurance, shape = null, lengthMinutes = 45, steadyWatts = 200, nudgeWatts = -20)

        assertEquals(
            listOf(WattBand(99, 117), WattBand(117, 135), WattBand(144, 162), WattBand(171, 189), WattBand(99, 117)),
            steps.map { it.watts },
        )
    }

    @Test
    fun `every length from 30 to 60 minutes fills the ride with contiguous steps and keeps minutes 10 to 25 inside the block`() {
        for (length in 30..60 step 5) {
            val steps = generateWorkout(WorkoutFamily.Endurance, shape = null, lengthMinutes = length, steadyWatts = 150, nudgeWatts = 0)

            assertEquals(0, steps.first().startSecond, "$length min starts at 0")
            assertEquals(length * 60, steps.last().endSecond, "$length min ends at its length")
            steps.zipWithNext { a, b -> assertEquals(a.endSecond, b.startSecond, "$length min has no gaps") }
            assertEquals(listOf(StepKind.WarmUp, StepKind.WarmUp, StepKind.WarmUp, StepKind.EnduranceBlock, StepKind.CoolDown), steps.map { it.kind })
            assertEquals(WattBand(143, 158), steps.single { it.kind == StepKind.EnduranceBlock }.watts, "$length min block")
            assertEquals(300, steps.last().endSecond - steps.last().startSecond, "$length min cools down for 5 minutes")
            val block = steps.single { it.kind == StepKind.EnduranceBlock }
            assertTrue(block.startSecond <= 10 * 60 && block.endSecond >= 25 * 60, "$length min block covers minutes 10–25")
        }
    }

    private fun warmUpSeconds(steps: List<WorkoutStep>) = steps.filter { it.kind == StepKind.WarmUp }.sumOf { it.endSecond - it.startSecond }

    private val easy = CadenceBand(80, 95)

    @Test
    fun `a 45-minute Short Intervals Workout rides 8 one-minute intervals at 150 percent with 2-minute recoveries, then a steady block`() {
        val intervals = (0 until 8).flatMap { rep ->
            val start = 480 + rep * 180
            listOf(
                WorkoutStep(start, start + 60, StepKind.Interval, WattBand(290, 310), CadenceBand(90, 105)),
                WorkoutStep(start + 60, start + 180, StepKind.Recovery, WattBand(130, 150), easy),
            )
        }
        assertEquals(
            listOf(
                WorkoutStep(0, 180, StepKind.WarmUp, WattBand(110, 130), easy),
                WorkoutStep(180, 360, StepKind.WarmUp, WattBand(130, 150), easy),
                WorkoutStep(360, 480, StepKind.WarmUp, WattBand(160, 180), easy),
            ) + intervals + listOf(
                WorkoutStep(1920, 2400, StepKind.SteadyBlock, WattBand(190, 210), easy),
                WorkoutStep(2400, 2700, StepKind.CoolDown, WattBand(110, 130), easy),
            ),
            generateWorkout(WorkoutFamily.Intervals, WorkoutShape.ShortIntervals, 45, steadyWatts = 200, nudgeWatts = 0),
        )
    }

    @Test
    fun `a 45-minute Short Climbs Workout climbs 4 five-minute hills in three rising stairs at 60 to 75 rpm with 3-minute recoveries`() {
        val climb = CadenceBand(60, 75)
        val climbs = (0 until 4).flatMap { rep ->
            val start = 480 + rep * 480
            listOf(
                WorkoutStep(start, start + 100, StepKind.Climb, WattBand(230, 250), climb),
                WorkoutStep(start + 100, start + 200, StepKind.Climb, WattBand(240, 260), climb),
                WorkoutStep(start + 200, start + 300, StepKind.Climb, WattBand(250, 270), climb),
                WorkoutStep(start + 300, start + 480, StepKind.Recovery, WattBand(130, 150), easy),
            )
        }
        val steps = generateWorkout(WorkoutFamily.Hills, WorkoutShape.ShortClimbs, 45, steadyWatts = 200, nudgeWatts = 0)

        assertEquals(climbs, steps.subList(3, steps.size - 1), "the main set fills the ride, with no steady block")
        assertEquals(WorkoutStep(2400, 2700, StepKind.CoolDown, WattBand(110, 130), easy), steps.last())
    }

    @Test
    fun `a 45-minute Quick Swings Workout swings 2 minutes under and 1 over twice in each of 3 reps, then a steady block`() {
        val under = WattBand(210, 230)
        val over = WattBand(260, 280)
        val swings = (0 until 3).flatMap { rep ->
            val start = 480 + rep * 540
            listOf(
                WorkoutStep(start, start + 120, StepKind.Under, under, easy),
                WorkoutStep(start + 120, start + 180, StepKind.Over, over, easy),
                WorkoutStep(start + 180, start + 300, StepKind.Under, under, easy),
                WorkoutStep(start + 300, start + 360, StepKind.Over, over, easy),
                WorkoutStep(start + 360, start + 540, StepKind.Recovery, WattBand(130, 150), easy),
            )
        }
        val steps = generateWorkout(WorkoutFamily.Variance, WorkoutShape.QuickSwings, 45, steadyWatts = 200, nudgeWatts = 0)

        assertEquals(swings + WorkoutStep(2100, 2400, StepKind.SteadyBlock, WattBand(190, 210), easy), steps.subList(3, steps.size - 1))
    }

    @Test
    fun `a stretched or shrunk Variance rep changes its under minutes, so every swing still ends over`() {
        // 50 minutes: 3 reps of 7 minutes; 30 minutes: 2 reps of 5.
        val longer = generateWorkout(WorkoutFamily.Variance, WorkoutShape.QuickSwings, 50, steadyWatts = 200, nudgeWatts = 0)
        assertEquals(
            listOf(StepKind.Under to 180, StepKind.Over to 60, StepKind.Under to 120, StepKind.Over to 60, StepKind.Recovery to 180),
            longer.subList(3, 8).map { it.kind to it.lengthSeconds },
        )
        val shorter = generateWorkout(WorkoutFamily.Variance, WorkoutShape.QuickSwings, 30, steadyWatts = 200, nudgeWatts = 0)
        assertEquals(
            listOf(StepKind.Under to 60, StepKind.Over to 60, StepKind.Under to 120, StepKind.Over to 60, StepKind.Recovery to 180),
            shorter.subList(3, 8).map { it.kind to it.lengthSeconds },
        )
        // Surges at 50 minutes: 5 reps of 4 minutes, 3 under and 1 over.
        val surges = generateWorkout(WorkoutFamily.Variance, WorkoutShape.Surges, 50, steadyWatts = 200, nudgeWatts = 0)
        assertEquals(
            listOf(StepKind.Under to 180, StepKind.Over to 60, StepKind.Recovery to 150),
            surges.subList(3, 6).map { it.kind to it.lengthSeconds },
        )
    }

    /** A shape's main set at one length: its reps, each rep's length, the steady block's and the last recovery's, in seconds. */
    private data class Scaled(val reps: Int, val repSeconds: Int, val steadySeconds: Int, val lastRecoverySeconds: Int)

    // Per length, 30 to 60 minutes; null where the shape doesn't fit.
    private val scaled = mapOf(
            WorkoutShape.ShortIntervals to listOf(Scaled(5, 60, 240, 120), Scaled(6, 60, 360, 120), Scaled(7, 60, 360, 120), Scaled(8, 60, 480, 120), Scaled(9, 60, 600, 120), Scaled(11, 60, 540, 120), Scaled(12, 60, 660, 120)),
            WorkoutShape.ClassicIntervals to listOf(Scaled(4, 105, 240, 120), Scaled(5, 105, 300, 135), Scaled(5, 120, 420, 120), Scaled(6, 120, 480, 120), Scaled(7, 120, 540, 120), Scaled(8, 120, 600, 120), Scaled(9, 120, 660, 120)),
            WorkoutShape.LongIntervals to listOf(Scaled(2, 285, 240, 180), Scaled(3, 240, 240, 180), Scaled(3, 270, 360, 150), Scaled(4, 240, 360, 150), Scaled(5, 225, 300, 195), Scaled(5, 255, 480, 165), Scaled(6, 240, 480, 150)),
            WorkoutShape.ShortClimbs to listOf(Scaled(2, 360, 60, 180), Scaled(3, 300, 0, 180), Scaled(3, 345, 0, 225), Scaled(4, 300, 0, 180), Scaled(5, 255, 0, 225), Scaled(5, 315, 0, 225), Scaled(6, 285, 0, 210)),
            WorkoutShape.SteadyClimbs to listOf(Scaled(2, 420, 0, 150), Scaled(2, 540, 60, 150), Scaled(3, 390, 0, 150), Scaled(3, 480, 0, 180), Scaled(3, 555, 60, 195), Scaled(4, 480, 0, 150), Scaled(4, 525, 120, 150)),
            WorkoutShape.LongClimbs to listOf(null, null, Scaled(2, 570, 0, 240), Scaled(2, 720, 0, 240), Scaled(2, 840, 60, 240), Scaled(3, 600, 0, 240), Scaled(3, 690, 0, 270)),
            WorkoutShape.QuickSwings to listOf(Scaled(2, 300, 180, 180), Scaled(2, 420, 240, 180), Scaled(3, 300, 180, 180), Scaled(3, 360, 300, 180), Scaled(3, 420, 420, 180), Scaled(4, 360, 360, 180), Scaled(4, 420, 420, 180)),
            WorkoutShape.LongSwings to listOf(null, null, Scaled(2, 540, 60, 240), Scaled(2, 720, 0, 240), Scaled(2, 840, 60, 240), Scaled(3, 600, 0, 240), Scaled(3, 660, 120, 240)),
            WorkoutShape.Surges to listOf(Scaled(2, 360, 120, 150), Scaled(3, 300, 60, 180), Scaled(3, 360, 60, 180), Scaled(4, 300, 120, 150), Scaled(5, 240, 240, 180), Scaled(5, 300, 240, 180), Scaled(6, 300, 120, 150)),
    )

    @Test
    fun `every shape scales to every length from 30 to 60 minutes by its reps and rep length, never by its watts`() {
        for ((shape, perLength) in scaled) {
            val wattsAt45 = workBands(generateWorkout(shape.family, shape, 45, steadyWatts = 200, nudgeWatts = 0))
            for ((length, expected) in WORKOUT_LENGTHS_MINUTES.zip(perLength)) {
                if (expected == null) continue
                val steps = generateWorkout(shape.family, shape, length, steadyWatts = 200, nudgeWatts = 0)
                val name = "$shape at $length min"

                assertEquals(0, steps.first().startSecond, name)
                assertEquals(length * 60, steps.last().endSecond, "$name ends at its length")
                steps.zipWithNext { a, b -> assertEquals(a.endSecond, b.startSecond, "$name has no gaps") }
                assertEquals(StepKind.CoolDown to 300, steps.last().kind to steps.last().lengthSeconds, name)
                val recoveries = steps.filter { it.kind == StepKind.Recovery }
                val firstRep = steps.drop(3).takeWhile { it.kind != StepKind.Recovery }
                val steady = steps.filter { it.kind == StepKind.SteadyBlock }
                assertEquals(
                    expected,
                    Scaled(recoveries.size, firstRep.sumOf { it.lengthSeconds }, steady.sumOf { it.lengthSeconds }, recoveries.last().lengthSeconds),
                    name,
                )
                assertEquals(wattsAt45, workBands(steps), "$name keeps its watts")
                if (steady.isNotEmpty()) assertEquals(steps[steps.size - 2], steady.single(), "$name holds the steady block just before the cool-down")
            }
        }
    }

    @Test
    fun `Long Climbs and Long Swings are unavailable for rides of 35 minutes or less, and every other shape fits every length`() {
        for (shape in WorkoutShape.entries) {
            for (length in WORKOUT_LENGTHS_MINUTES) {
                val long = shape == WorkoutShape.LongClimbs || shape == WorkoutShape.LongSwings
                assertEquals(!(long && length <= 35), shape.fitsIn(length), "$shape at $length min")
            }
        }
        assertEquals(40, WorkoutShape.LongClimbs.shortestLengthMinutes)
        assertEquals(30, WorkoutShape.ShortClimbs.shortestLengthMinutes)
        assertFailsWith<IllegalArgumentException> {
            generateWorkout(WorkoutFamily.Variance, WorkoutShape.LongSwings, 35, steadyWatts = 200, nudgeWatts = 0)
        }
    }

    /** The distinct watt bands of a Workout's work steps. */
    private fun workBands(steps: List<WorkoutStep>) =
        steps.filter { it.kind in setOf(StepKind.Interval, StepKind.Climb, StepKind.Under, StepKind.Over) }.map { it.watts }.toSet()
}
