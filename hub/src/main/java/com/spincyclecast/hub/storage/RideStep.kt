package com.spincyclecast.hub.storage

import androidx.room.Entity
import androidx.room.ForeignKey
import com.spincyclecast.hub.workout.CadenceBand
import com.spincyclecast.hub.workout.StepKind
import com.spincyclecast.hub.workout.WattBand
import com.spincyclecast.hub.workout.WorkoutStep

/**
 * One of a Workout ride's steps as generated when the ride started. Steps are
 * frozen: tuning the generator later never rewrites them.
 */
@Entity(
    tableName = "ride_step",
    primaryKeys = ["rideId", "position"],
    foreignKeys = [
        ForeignKey(entity = Ride::class, parentColumns = ["id"], childColumns = ["rideId"], onDelete = ForeignKey.CASCADE),
    ],
)
data class RideStep(
    val rideId: Long,
    /** The step's place in the Workout, from 0. */
    val position: Int,
    val startSecond: Int,
    val endSecond: Int,
    val kind: StepKind,
    val wattsLow: Int,
    val wattsHigh: Int,
    val cadenceLowRpm: Int,
    val cadenceHighRpm: Int,
) {
    fun toWorkoutStep() = WorkoutStep(
        startSecond = startSecond,
        endSecond = endSecond,
        kind = kind,
        watts = WattBand(wattsLow, wattsHigh),
        cadence = CadenceBand(cadenceLowRpm, cadenceHighRpm),
    )
}

fun WorkoutStep.toRideStep(rideId: Long, position: Int) = RideStep(
    rideId = rideId,
    position = position,
    startSecond = startSecond,
    endSecond = endSecond,
    kind = kind,
    wattsLow = watts.low,
    wattsHigh = watts.high,
    cadenceLowRpm = cadence.lowRpm,
    cadenceHighRpm = cadence.highRpm,
)

/** A Workout ride's frozen steps in the generator's form; none for a Free Ride. */
suspend fun RideDao.workoutSteps(rideId: Long): List<WorkoutStep> =
    steps(rideId).map { it.toWorkoutStep() }
