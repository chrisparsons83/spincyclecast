package com.spincyclecast.hub.workout

import com.spincyclecast.hub.storage.WorkoutFamily

/**
 * Where each Workout Family's rotation through its Workout Shapes stands,
 * worked out from history rather than stored: [lastRidden] is the shape of the
 * last saved Workout in each family, whatever was actually ridden, swaps and
 * early ends included.
 */
class ShapeRotation(private val lastRidden: Map<WorkoutFamily, WorkoutShape>) {

    /**
     * The shape after the last one ridden in [family], skipping shapes too long
     * for a ride of [lengthMinutes]; a family never ridden starts at its first.
     * Null for Endurance, which has no shapes.
     */
    fun next(family: WorkoutFamily, lengthMinutes: Int): WorkoutShape? {
        val shapes = WorkoutShape.of(family)
        if (shapes.isEmpty()) return null
        val start = lastRidden[family]?.let { shapes.indexOf(it) + 1 } ?: 0
        return (shapes.indices)
            .map { shapes[(start + it) % shapes.size] }
            .first { it.fitsIn(lengthMinutes) }
    }
}
