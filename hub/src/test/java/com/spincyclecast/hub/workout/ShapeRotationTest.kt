package com.spincyclecast.hub.workout

import com.spincyclecast.hub.storage.WorkoutFamily
import kotlin.test.Test
import kotlin.test.assertEquals

class ShapeRotationTest {

    @Test
    fun `a family never ridden starts its rotation at its first shape`() {
        val rotation = ShapeRotation(lastRidden = emptyMap())

        assertEquals(WorkoutShape.ShortIntervals, rotation.next(WorkoutFamily.Intervals, lengthMinutes = 45))
        assertEquals(WorkoutShape.ShortClimbs, rotation.next(WorkoutFamily.Hills, lengthMinutes = 45))
        assertEquals(WorkoutShape.QuickSwings, rotation.next(WorkoutFamily.Variance, lengthMinutes = 45))
    }

    @Test
    fun `the next shape is the one after the last ridden in that family, round to the first again`() {
        val rotation = ShapeRotation(
            mapOf(
                WorkoutFamily.Intervals to WorkoutShape.ShortIntervals,
                WorkoutFamily.Hills to WorkoutShape.LongClimbs,
                WorkoutFamily.Variance to WorkoutShape.LongSwings,
            ),
        )

        assertEquals(WorkoutShape.ClassicIntervals, rotation.next(WorkoutFamily.Intervals, lengthMinutes = 45))
        assertEquals(WorkoutShape.ShortClimbs, rotation.next(WorkoutFamily.Hills, lengthMinutes = 45))
        assertEquals(WorkoutShape.Surges, rotation.next(WorkoutFamily.Variance, lengthMinutes = 45))
    }

    @Test
    fun `a shape too long for the ride is skipped`() {
        val rotation = ShapeRotation(
            mapOf(WorkoutFamily.Hills to WorkoutShape.SteadyClimbs, WorkoutFamily.Variance to WorkoutShape.QuickSwings),
        )

        assertEquals(WorkoutShape.ShortClimbs, rotation.next(WorkoutFamily.Hills, lengthMinutes = 35))
        assertEquals(WorkoutShape.LongClimbs, rotation.next(WorkoutFamily.Hills, lengthMinutes = 40))
        assertEquals(WorkoutShape.Surges, rotation.next(WorkoutFamily.Variance, lengthMinutes = 30))
    }
}
