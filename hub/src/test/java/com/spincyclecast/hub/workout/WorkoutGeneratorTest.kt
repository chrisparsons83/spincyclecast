package com.spincyclecast.hub.workout

import com.spincyclecast.hub.storage.WorkoutFamily
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class WorkoutGeneratorTest {

    private val easy = CadenceBand(80, 95)
    private val spin = CadenceBand(60, 70)

    @Test
    fun `a 60-minute Endurance Workout warms up for 2 minutes, holds one block at 95 to 105 percent and cools down for 2`() {
        assertEquals(
            listOf(
                WorkoutStep(0, 120, StepKind.WarmUp, WattBand(78, 91), spin),
                WorkoutStep(120, 3480, StepKind.EnduranceBlock, WattBand(124, 137), easy),
                WorkoutStep(3480, 3600, StepKind.CoolDown, WattBand(78, 91), spin),
            ),
            generateWorkout(WorkoutFamily.Endurance, shape = null, lengthMinutes = 60, steadyWatts = 130, nudgeWatts = 0),
        )
    }

    @Test
    fun `the nudge scales every step from the nudged Steady Watts`() {
        val steps = generateWorkout(WorkoutFamily.Endurance, shape = null, lengthMinutes = 45, steadyWatts = 200, nudgeWatts = -20)

        assertEquals(listOf(WattBand(108, 126), WattBand(171, 189), WattBand(108, 126)), steps.map { it.watts })
    }

    @Test
    fun `every length from 30 to 60 minutes is the same three Endurance steps, with minutes 10 to 25 inside the block`() {
        for (length in WORKOUT_LENGTHS_MINUTES) {
            val steps = generateWorkout(WorkoutFamily.Endurance, shape = null, lengthMinutes = length, steadyWatts = 150, nudgeWatts = 0)

            assertEquals(
                listOf(
                    Triple(StepKind.WarmUp, 0, 120),
                    Triple(StepKind.EnduranceBlock, 120, length * 60 - 120),
                    Triple(StepKind.CoolDown, length * 60 - 120, length * 60),
                ),
                steps.map { Triple(it.kind, it.startSecond, it.endSecond) },
                "$length min",
            )
            val block = steps[1]
            assertTrue(block.startSecond <= 10 * 60 && block.endSecond >= 25 * 60, "$length min block covers minutes 10–25")
        }
    }

    @Test
    fun `every Intervals, Hills and Variance Workout opens with 2 minutes at 65 percent and 3 at 100, and ends with 2 at 65`() {
        for (shape in WorkoutShape.entries) {
            for (length in WORKOUT_LENGTHS_MINUTES.filter(shape::fitsIn)) {
                val steps = generateWorkout(shape.family, shape, length, steadyWatts = 200, nudgeWatts = 0)

                assertEquals(
                    listOf(
                        WorkoutStep(0, 120, StepKind.WarmUp, WattBand(120, 140), spin),
                        WorkoutStep(120, 300, StepKind.WarmUp, WattBand(190, 210), easy),
                        WorkoutStep(length * 60 - 120, length * 60, StepKind.CoolDown, WattBand(120, 140), spin),
                    ),
                    steps.take(2) + steps.last(),
                    "$shape at $length min",
                )
                assertEquals(2, steps.count { it.kind == StepKind.WarmUp }, "$shape at $length min")
            }
        }
    }

    @Test
    fun `at 130 W Steady Watts, each shape's work, recovery and steady steps have their watt bands`() {
        fun bands(shape: WorkoutShape) = generateWorkout(shape.family, shape, 45, steadyWatts = 130, nudgeWatts = 0)
            .drop(2).dropLast(1)
            .map { it.kind to it.watts }
            .toSet()
        val recovery = StepKind.Recovery to WattBand(104, 124)
        val steady = StepKind.SteadyBlock to WattBand(124, 137)

        assertEquals(setOf(StepKind.Interval to WattBand(169, 202), recovery, steady), bands(WorkoutShape.ShortIntervals))
        assertEquals(setOf(StepKind.Interval to WattBand(163, 195), recovery, steady), bands(WorkoutShape.ClassicIntervals))
        assertEquals(setOf(StepKind.Interval to WattBand(156, 189), recovery, steady), bands(WorkoutShape.LongIntervals))
        assertEquals(
            setOf(StepKind.Under to WattBand(137, 150), StepKind.Over to WattBand(163, 189), recovery, steady),
            bands(WorkoutShape.QuickSwings),
        )
    }

    @Test
    fun `a 45-minute Short Intervals Workout rides 8 one-minute intervals at 130 to 155 percent with 2-minute recoveries, then a steady block`() {
        val intervals = (0 until 8).flatMap { rep ->
            val start = 300 + rep * 180
            listOf(
                WorkoutStep(start, start + 60, StepKind.Interval, WattBand(260, 310), CadenceBand(90, 105)),
                WorkoutStep(start + 60, start + 180, StepKind.Recovery, WattBand(160, 190), easy),
            )
        }
        assertEquals(
            listOf(
                WorkoutStep(0, 120, StepKind.WarmUp, WattBand(120, 140), spin),
                WorkoutStep(120, 300, StepKind.WarmUp, WattBand(190, 210), easy),
            ) + intervals + listOf(
                WorkoutStep(1740, 2580, StepKind.SteadyBlock, WattBand(190, 210), easy),
                WorkoutStep(2580, 2700, StepKind.CoolDown, WattBand(120, 140), spin),
            ),
            generateWorkout(WorkoutFamily.Intervals, WorkoutShape.ShortIntervals, 45, steadyWatts = 200, nudgeWatts = 0),
        )
    }

    @Test
    fun `a 45-minute Short Climbs Workout climbs 4 five-minute hills in three rising stairs at 60 to 75 rpm with 3-minute recoveries`() {
        val climb = CadenceBand(60, 75)
        val climbs = (0 until 4).flatMap { rep ->
            val start = 300 + rep * 480
            listOf(
                WorkoutStep(start, start + 100, StepKind.Climb, WattBand(230, 250), climb),
                WorkoutStep(start + 100, start + 200, StepKind.Climb, WattBand(240, 260), climb),
                WorkoutStep(start + 200, start + 300, StepKind.Climb, WattBand(250, 270), climb),
                WorkoutStep(start + 300, start + 480, StepKind.Recovery, WattBand(160, 190), easy),
            )
        }
        val steps = generateWorkout(WorkoutFamily.Hills, WorkoutShape.ShortClimbs, 45, steadyWatts = 200, nudgeWatts = 0)

        assertEquals(climbs, steps.subList(2, steps.size - 2), "the main set comes straight after the warm-up")
        assertEquals(WorkoutStep(2220, 2580, StepKind.SteadyBlock, WattBand(190, 210), easy), steps[steps.size - 2])
    }

    @Test
    fun `a 45-minute Quick Swings Workout swings 2 minutes under and 1 over twice in each of 3 reps, then a steady block`() {
        val under = WattBand(210, 230)
        val over = WattBand(250, 290)
        val swings = (0 until 3).flatMap { rep ->
            val start = 300 + rep * 540
            listOf(
                WorkoutStep(start, start + 120, StepKind.Under, under, easy),
                WorkoutStep(start + 120, start + 180, StepKind.Over, over, easy),
                WorkoutStep(start + 180, start + 300, StepKind.Under, under, easy),
                WorkoutStep(start + 300, start + 360, StepKind.Over, over, easy),
                WorkoutStep(start + 360, start + 540, StepKind.Recovery, WattBand(160, 190), easy),
            )
        }
        val steps = generateWorkout(WorkoutFamily.Variance, WorkoutShape.QuickSwings, 45, steadyWatts = 200, nudgeWatts = 0)

        assertEquals(swings + WorkoutStep(1920, 2580, StepKind.SteadyBlock, WattBand(190, 210), easy), steps.subList(2, steps.size - 1))
    }

    @Test
    fun `a stretched or shrunk Variance rep changes its under minutes, so every swing still ends over`() {
        // 50 minutes: 3 reps of 7 minutes; 30 minutes: 2 reps of 5.
        val longer = generateWorkout(WorkoutFamily.Variance, WorkoutShape.QuickSwings, 50, steadyWatts = 200, nudgeWatts = 0)
        assertEquals(
            listOf(StepKind.Under to 180, StepKind.Over to 60, StepKind.Under to 120, StepKind.Over to 60, StepKind.Recovery to 180),
            longer.subList(2, 7).map { it.kind to it.lengthSeconds },
        )
        val shorter = generateWorkout(WorkoutFamily.Variance, WorkoutShape.QuickSwings, 30, steadyWatts = 200, nudgeWatts = 0)
        assertEquals(
            listOf(StepKind.Under to 60, StepKind.Over to 60, StepKind.Under to 120, StepKind.Over to 60, StepKind.Recovery to 180),
            shorter.subList(2, 7).map { it.kind to it.lengthSeconds },
        )
        // Surges at 30 minutes: 2 reps of 6 minutes, one more under minute than the 45-minute rep's 5.
        val surges = generateWorkout(WorkoutFamily.Variance, WorkoutShape.Surges, 30, steadyWatts = 200, nudgeWatts = 0)
        assertEquals(
            listOf(StepKind.Under to 300, StepKind.Over to 60, StepKind.Recovery to 150),
            surges.subList(2, 5).map { it.kind to it.lengthSeconds },
        )
    }

    /**
     * A shape's main set at one length: its reps, each rep's length, the steady block's whole minutes, and the last
     * recovery, which takes the seconds left over.
     */
    private data class Scaled(val reps: Int, val rep: String, val steadyMinutes: Int, val lastRecovery: String)

    // Per length, 30 to 60 minutes; null where the shape doesn't fit.
    private val scaled = mapOf(
        WorkoutShape.ShortIntervals to listOf(Scaled(5, "1:00", 8, "2:00"), Scaled(6, "1:00", 10, "2:00"), Scaled(7, "1:00", 12, "2:00"), Scaled(8, "1:00", 14, "2:00"), Scaled(9, "1:00", 16, "2:00"), Scaled(10, "1:00", 18, "2:00"), Scaled(11, "1:00", 20, "2:00")),
        WorkoutShape.ClassicIntervals to listOf(Scaled(4, "1:45", 8, "2:00"), Scaled(4, "2:15", 11, "2:00"), Scaled(5, "2:00", 13, "2:00"), Scaled(6, "2:00", 14, "2:00"), Scaled(7, "2:00", 15, "2:00"), Scaled(8, "2:00", 16, "2:00"), Scaled(8, "2:00", 21, "2:00")),
        WorkoutShape.LongIntervals to listOf(Scaled(2, "4:45", 8, "3:00"), Scaled(3, "4:00", 8, "3:00"), Scaled(3, "4:45", 11, "2:45"), Scaled(4, "4:00", 12, "2:30"), Scaled(5, "3:30", 13, "2:30"), Scaled(5, "4:00", 15, "3:00"), Scaled(6, "3:45", 15, "3:00")),
        WorkoutShape.ShortClimbs to listOf(Scaled(2, "6:00", 5, "3:00"), Scaled(3, "5:00", 4, "3:00"), Scaled(3, "5:45", 6, "3:45"), Scaled(4, "5:00", 6, "3:00"), Scaled(5, "4:30", 5, "3:30"), Scaled(5, "5:00", 8, "3:00"), Scaled(6, "4:45", 6, "3:30")),
        WorkoutShape.SteadyClimbs to listOf(Scaled(2, "7:15", 3, "3:00"), Scaled(2, "8:45", 5, "3:00"), Scaled(3, "7:00", 4, "3:00"), Scaled(3, "8:00", 6, "3:00"), Scaled(3, "9:00", 8, "3:00"), Scaled(4, "7:30", 8, "2:30"), Scaled(4, "8:15", 10, "2:30")),
        WorkoutShape.LongClimbs to listOf(null, null, Scaled(2, "10:30", 4, "4:00"), Scaled(2, "12:00", 6, "4:00"), Scaled(2, "13:30", 8, "4:00"), Scaled(3, "10:00", 6, "4:00"), Scaled(3, "11:15", 7, "4:15")),
        WorkoutShape.QuickSwings to listOf(Scaled(2, "5:00", 7, "3:00"), Scaled(2, "7:00", 8, "3:00"), Scaled(3, "5:00", 9, "3:00"), Scaled(3, "6:00", 11, "3:00"), Scaled(3, "7:00", 13, "3:00"), Scaled(4, "6:00", 12, "3:00"), Scaled(4, "6:00", 17, "3:00")),
        WorkoutShape.LongSwings to listOf(null, Scaled(2, "9:00", 2, "4:00"), Scaled(2, "10:00", 5, "4:00"), Scaled(2, "12:00", 6, "4:00"), Scaled(2, "14:00", 7, "4:00"), Scaled(3, "10:00", 6, "4:00"), Scaled(3, "11:00", 8, "4:00")),
        WorkoutShape.Surges to listOf(Scaled(2, "6:00", 6, "2:30"), Scaled(3, "5:00", 5, "3:00"), Scaled(3, "6:00", 7, "3:00"), Scaled(4, "5:00", 8, "2:30"), Scaled(5, "5:00", 5, "3:00"), Scaled(5, "5:00", 10, "3:00"), Scaled(6, "5:00", 8, "2:30")),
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
                assertEquals(StepKind.CoolDown to 120, steps.last().kind to steps.last().lengthSeconds, name)
                val recoveries = steps.filter { it.kind == StepKind.Recovery }
                val firstRep = steps.drop(2).takeWhile { it.kind != StepKind.Recovery }
                val steady = steps.filter { it.kind == StepKind.SteadyBlock }
                val repSeconds = firstRep.sumOf { it.lengthSeconds }
                assertEquals(
                    expected,
                    Scaled(
                        recoveries.size,
                        clock(repSeconds),
                        steady.sumOf { it.lengthSeconds } / 60,
                        clock(recoveries.last().lengthSeconds),
                    ),
                    name,
                )
                assertEquals(
                    List(recoveries.size - 1) { shape.recoverySeconds },
                    recoveries.dropLast(1).map { it.lengthSeconds },
                    "$name keeps its recoveries",
                )
                assertEquals(0, steady.sumOf { it.lengthSeconds } % 60, "$name holds the steady block for whole minutes")
                assertEquals(wattsAt45, workBands(steps), "$name keeps its watts")
                if (steady.isNotEmpty()) assertEquals(steps[steps.size - 2], steady.single(), "$name holds the steady block just before the cool-down")
            }
        }
    }

    @Test
    fun `Long Climbs need 40 minutes and Long Swings 35, and every other shape fits every length`() {
        for (shape in WorkoutShape.entries) {
            val shortest = when (shape) {
                WorkoutShape.LongClimbs -> 40
                WorkoutShape.LongSwings -> 35
                else -> 30
            }
            for (length in WORKOUT_LENGTHS_MINUTES) {
                assertEquals(length >= shortest, shape.fitsIn(length), "$shape at $length min")
            }
            assertEquals(shortest, shape.shortestLengthMinutes, "$shape")
        }
        assertFailsWith<IllegalArgumentException> {
            generateWorkout(WorkoutFamily.Variance, WorkoutShape.LongSwings, 30, steadyWatts = 200, nudgeWatts = 0)
        }
    }

    private fun clock(seconds: Int) = "%d:%02d".format(seconds / 60, seconds % 60)

    /** The distinct watt bands of a Workout's work steps. */
    private fun workBands(steps: List<WorkoutStep>) =
        steps.filter { it.kind in setOf(StepKind.Interval, StepKind.Climb, StepKind.Under, StepKind.Over) }.map { it.watts }.toSet()
}
