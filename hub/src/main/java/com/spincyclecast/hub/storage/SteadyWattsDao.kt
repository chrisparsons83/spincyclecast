package com.spincyclecast.hub.storage

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface SteadyWattsDao {
    @Insert
    suspend fun insert(change: SteadyWattsChange)

    /** Every change, newest first; the first is the current Steady Watts. */
    @Query("SELECT * FROM steady_watts_change ORDER BY changedAt DESC, id DESC")
    fun changes(): Flow<List<SteadyWattsChange>>

    @Query("SELECT * FROM steady_watts_change ORDER BY changedAt DESC, id DESC LIMIT 1")
    suspend fun latest(): SteadyWattsChange?
}
