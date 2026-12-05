package com.spincyclecast.hub.workout

import com.spincyclecast.hub.storage.WorkoutFamily
import kotlin.test.Test
import kotlin.test.assertEquals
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
            generateWorkout(WorkoutFamily.Endurance, lengthMinutes = 60, steadyWatts = 200, nudgeWatts = 0),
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
            generateWorkout(WorkoutFamily.Endurance, lengthMinutes = 30, steadyWatts = 200, nudgeWatts = 0),
        )
        assertEquals(360, warmUpSeconds(generateWorkout(WorkoutFamily.Endurance, 35, 200, 0)))
        assertEquals(480, warmUpSeconds(generateWorkout(WorkoutFamily.Endurance, 40, 200, 0)))
    }

    @Test
    fun `the nudge scales every step from the nudged Steady Watts`() {
        val steps = generateWorkout(WorkoutFamily.Endurance, lengthMinutes = 45, steadyWatts = 200, nudgeWatts = -20)

        assertEquals(
            listOf(WattBand(99, 117), WattBand(117, 135), WattBand(144, 162), WattBand(171, 189), WattBand(99, 117)),
            steps.map { it.watts },
        )
    }

    @Test
    fun `every length from 30 to 60 minutes fills the ride with contiguous steps and keeps minutes 10 to 25 inside the block`() {
        for (length in 30..60 step 5) {
            val steps = generateWorkout(WorkoutFamily.Endurance, lengthMinutes = length, steadyWatts = 150, nudgeWatts = 0)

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
}
