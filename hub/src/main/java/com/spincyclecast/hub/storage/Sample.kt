package com.spincyclecast.hub.storage

import androidx.room.Entity
import androidx.room.ForeignKey

/**
 * One second of a ride's recorded telemetry: the latest watts, cadence,
 * resistance and HR, each empty when no fresh value was received. Kept forever;
 * estimates never become Samples.
 */
@Entity(
    tableName = "sample",
    primaryKeys = ["rideId", "secondOffset"],
    foreignKeys = [
        ForeignKey(entity = Ride::class, parentColumns = ["id"], childColumns = ["rideId"], onDelete = ForeignKey.CASCADE),
    ],
)
data class Sample(
    val rideId: Long,
    /** Seconds of riding before this one: the first Sample is 0. */
    val secondOffset: Int,
    val watts: Int?,
    val cadenceRpm: Double?,
    /** The console's resistance number, 1–100. */
    val resistance: Int?,
    val heartRateBpm: Int?,
)
