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

    @Insert
    suspend fun insert(sample: Sample)

    @Query("SELECT * FROM sample WHERE rideId = :rideId ORDER BY secondOffset")
    suspend fun samples(rideId: Long): List<Sample>
}
