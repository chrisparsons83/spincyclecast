package com.spincyclecast.hub.storage

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.PrimaryKey
import com.spincyclecast.hub.ride.RideSummary
import com.spincyclecast.hub.workout.WorkoutShape
import java.time.Instant

/**
 * One recorded session on the bike. Written when the ride starts and completed
 * with its summary when it ends. Its pauses are start/end pairs in the pause
 * table.
 *
 * Steps and the Steady Watts offer arrive with the tickets that record them,
 * each through a migration.
 */
@Entity(tableName = "ride")
data class Ride(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val startedAt: Instant,
    /** The rider's time zone when the ride started, as an IANA id. */
    val timeZone: String,
    val mode: RideMode,
    /** Null for a Free Ride, which has no planned length. */
    val plannedLengthSeconds: Int? = null,
    /** Seconds ridden; null until the ride ends. */
    val actualLengthSeconds: Int? = null,
    val workoutFamily: WorkoutFamily? = null,
    /** Null for a Free Ride and for Endurance, which has no shapes. */
    val workoutShape: WorkoutShape? = null,
    /** Steady Watts when the ride started; null for a Free Ride. */
    val steadyWatts: Int? = null,
    /** The ride's Steady Watts nudge (this ride only, never moves Steady Watts); null for a Free Ride. */
    val nudgeWatts: Int? = null,
    val hrBandLowBpm: Int? = null,
    val hrBandHighBpm: Int? = null,
    val status: RideStatus = RideStatus.Incomplete,
    @Embedded(prefix = "summary_") val summary: RideSummary? = null,
)

enum class RideMode { FreeRide, Workout }

enum class WorkoutFamily { Endurance, Intervals, Hills, Variance }

enum class RideStatus { Incomplete, Complete }
