package com.spincyclecast.hub.storage

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface WatchProgressDao {
    @Query("SELECT * FROM watch_progress WHERE videoId = :videoId")
    suspend fun progress(videoId: String): WatchProgress?

    /** Every video's Watch Progress, kept current. */
    @Query("SELECT * FROM watch_progress")
    fun all(): Flow<List<WatchProgress>>

    @Upsert
    suspend fun save(progress: WatchProgress)
}
