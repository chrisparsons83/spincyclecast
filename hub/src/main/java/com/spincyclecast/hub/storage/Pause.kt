package com.spincyclecast.hub.storage

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.Instant

/**
 * One time the rider paused a ride, as a start/end pair. The end is null while
 * the ride is still paused. A pause stops the ride clock and writes no Samples,
 * so paused time is not riding time.
 */
@Entity(
    tableName = "pause",
    foreignKeys = [
        ForeignKey(entity = Ride::class, parentColumns = ["id"], childColumns = ["rideId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("rideId")],
)
data class Pause(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val rideId: Long,
    /** When the rider paused, in wall-clock time. */
    val startedAt: Instant,
    /** When the rider resumed, or when the ride ended while still paused; null until then. */
    val endedAt: Instant? = null,
)
