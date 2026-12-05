package com.spincyclecast.hub.workout

import com.spincyclecast.hub.storage.WorkoutFamily

/**
 * The fixed step patterns every Workout Family but Endurance rotates through, in
 * rotation order within each family. Each is written for a 45-minute ride:
 * [reps] work efforts of [repSeconds], each followed by a recovery of
 * [recoverySeconds]. The generator scales them to the ride's length.
 */
enum class WorkoutShape(
    val family: WorkoutFamily,
    val reps: Int,
    val repSeconds: Int,
    val recoverySeconds: Int,
) {
    ShortIntervals(WorkoutFamily.Intervals, reps = 8, repSeconds = 60, recoverySeconds = 120),
    ClassicIntervals(WorkoutFamily.Intervals, reps = 6, repSeconds = 120, recoverySeconds = 120),
    LongIntervals(WorkoutFamily.Intervals, reps = 4, repSeconds = 240, recoverySeconds = 150),
    ShortClimbs(WorkoutFamily.Hills, reps = 4, repSeconds = 300, recoverySeconds = 180),
    SteadyClimbs(WorkoutFamily.Hills, reps = 3, repSeconds = 480, recoverySeconds = 150),
    LongClimbs(WorkoutFamily.Hills, reps = 2, repSeconds = 720, recoverySeconds = 240),
    QuickSwings(WorkoutFamily.Variance, reps = 3, repSeconds = 360, recoverySeconds = 180),
    LongSwings(WorkoutFamily.Variance, reps = 2, repSeconds = 720, recoverySeconds = 240),
    Surges(WorkoutFamily.Variance, reps = 4, repSeconds = 300, recoverySeconds = 150),
    ;

    companion object {
        /** [family]'s shapes in rotation order; none for Endurance, which has no shapes. */
        fun of(family: WorkoutFamily): List<WorkoutShape> = entries.filter { it.family == family }
    }
}
