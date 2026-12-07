package com.spincyclecast.hub.storage

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.PrimaryKey
import com.spincyclecast.hub.ride.RideSummary
import com.spincyclecast.hub.workout.SteadyWattsOffer
import com.spincyclecast.hub.workout.WorkoutShape
import java.time.Instant

/**
 * One recorded ride on the bike. Written when the ride starts and completed
 * with its summary when it ends, and any Steady Watts offer made after it.
 * Its pauses are start/end pairs in the pause table, and a Workout's frozen
 * steps are in the ride_step table.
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
    /** The change to Steady Watts offered after the ride, with the rider's answer; null when none was offered. */
    @Embedded(prefix = "offer_") val steadyWattsOffer: SteadyWattsOffer? = null,
    /**
     * The private YouTube playlist holding the ride's Ride Queue, kept so it
     * can be deleted once a later ride has written its own; null when none was
     * written or it has been deleted.
     */
    val playlistId: String? = null,
)

enum class RideMode { FreeRide, Workout }

enum class WorkoutFamily { Endurance, Intervals, Hills, Variance }

enum class RideStatus { Incomplete, Complete }

/** The Steady Watts this ride's steps were scaled from, its nudge included; null for a Free Ride. */
fun Ride.nudgedSteadyWatts(): Int? = steadyWatts?.let { it + (nudgeWatts ?: 0) }
