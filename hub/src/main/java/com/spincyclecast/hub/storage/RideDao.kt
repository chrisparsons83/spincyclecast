package com.spincyclecast.hub.storage

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update

@Dao
interface RideDao {
    /** Returns the new ride's id. */
    @Insert
    suspend fun insert(ride: Ride): Long

    @Update
    suspend fun update(ride: Ride)

    @Query("SELECT * FROM ride WHERE id = :id")
    suspend fun ride(id: Long): Ride?

    /** Deletes a ride along with its Samples and pauses. */
    @Query("DELETE FROM ride WHERE id = :id")
    suspend fun delete(id: Long)

    @Insert
    suspend fun insert(sample: Sample)

    @Query("SELECT * FROM sample WHERE rideId = :rideId ORDER BY secondOffset")
    suspend fun samples(rideId: Long): List<Sample>

    /** Returns the new pause's id. */
    @Insert
    suspend fun insert(pause: Pause): Long

    @Update
    suspend fun update(pause: Pause)

    @Query("SELECT * FROM pause WHERE rideId = :rideId ORDER BY startedAt")
    suspend fun pauses(rideId: Long): List<Pause>
}
