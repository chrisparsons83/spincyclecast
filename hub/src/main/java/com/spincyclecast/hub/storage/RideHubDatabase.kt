package com.spincyclecast.hub.storage

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import java.time.Instant

/**
 * The Ride Hub's history. The real database and the Sandbox (ADR 0003) are two
 * files with this one schema. Upgrades go through migrations only, never the
 * destructive fallback; every schema version is exported to `hub/schemas`.
 */
@Database(entities = [Ride::class, Sample::class], version = RideHubDatabase.VERSION)
@TypeConverters(StorageConverters::class)
abstract class RideHubDatabase : RoomDatabase() {
    abstract fun rides(): RideDao

    companion object {
        /** Bump with a migration in [MIGRATIONS]; the build exports the new schema. */
        const val VERSION = 1

        /** Migrations between schema versions, oldest first. */
        val MIGRATIONS = emptyArray<Migration>()

        const val REAL_FILE = "ride-hub.db"
        const val SANDBOX_FILE = "ride-hub-sandbox.db"

        fun open(context: Context, file: String): RideHubDatabase =
            Room.databaseBuilder(context, RideHubDatabase::class.java, file)
                .addMigrations(*MIGRATIONS)
                .build()
    }
}

internal class StorageConverters {
    @TypeConverter
    fun fromInstant(instant: Instant): Long = instant.toEpochMilli()

    @TypeConverter
    fun toInstant(epochMillis: Long): Instant = Instant.ofEpochMilli(epochMillis)
}
