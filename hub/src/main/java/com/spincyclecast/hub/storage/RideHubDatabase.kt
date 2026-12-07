package com.spincyclecast.hub.storage

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import java.time.Instant
import kotlin.coroutines.CoroutineContext

/**
 * The Ride Hub's history. The real database and the Sandbox (ADR 0003) are two
 * files with this one schema. Upgrades go through migrations only, never the
 * destructive fallback; every schema version is exported to `hub/schemas`.
 */
@Database(
    entities = [Ride::class, Sample::class, Pause::class, RideStep::class, SteadyWattsChange::class, RideQueueEntry::class, WatchProgress::class],
    version = RideHubDatabase.VERSION,
)
@TypeConverters(StorageConverters::class)
abstract class RideHubDatabase : RoomDatabase() {
    abstract fun rides(): RideDao

    abstract fun steadyWatts(): SteadyWattsDao

    abstract fun watchProgress(): WatchProgressDao

    companion object {
        /** Bump with a migration in [MIGRATIONS]; the build exports the new schema. */
        const val VERSION = 8

        /** Rides became pausable: each pause is a start/end pair on its own row. */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `pause` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `rideId` INTEGER NOT NULL,
                        `startedAt` INTEGER NOT NULL,
                        `endedAt` INTEGER,
                        FOREIGN KEY(`rideId`) REFERENCES `ride`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_pause_rideId` ON `pause` (`rideId`)")
            }
        }

        /** Summaries now count the short Signal Lost gaps they estimated. */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `ride` ADD COLUMN `summary_estimatedSeconds` INTEGER")
            }
        }

        /**
         * Workouts arrived: a ride's frozen steps, the Steady Watts change log,
         * and each step's time in band in the summary.
         */
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `ride_step` (
                        `rideId` INTEGER NOT NULL,
                        `position` INTEGER NOT NULL,
                        `startSecond` INTEGER NOT NULL,
                        `endSecond` INTEGER NOT NULL,
                        `kind` TEXT NOT NULL,
                        `wattsLow` INTEGER NOT NULL,
                        `wattsHigh` INTEGER NOT NULL,
                        `cadenceLowRpm` INTEGER NOT NULL,
                        `cadenceHighRpm` INTEGER NOT NULL,
                        PRIMARY KEY(`rideId`, `position`),
                        FOREIGN KEY(`rideId`) REFERENCES `ride`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `steady_watts_change` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `changedAt` INTEGER NOT NULL,
                        `oldWatts` INTEGER,
                        `newWatts` INTEGER NOT NULL,
                        `reason` TEXT NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL("ALTER TABLE `ride` ADD COLUMN `summary_stepSecondsInBand` TEXT")
            }
        }

        /**
         * Steady Watts offers arrived: each ride's Watts at Target HR in the
         * summary, and the offer made after the ride with the rider's answer.
         */
        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `ride` ADD COLUMN `summary_wattsAtTargetHr` REAL")
                db.execSQL("ALTER TABLE `ride` ADD COLUMN `offer_fromWatts` INTEGER")
                db.execSQL("ALTER TABLE `ride` ADD COLUMN `offer_toWatts` INTEGER")
                db.execSQL("ALTER TABLE `ride` ADD COLUMN `offer_reason` TEXT")
                db.execSQL("ALTER TABLE `ride` ADD COLUMN `offer_evidenceWatts` REAL")
                db.execSQL("ALTER TABLE `ride` ADD COLUMN `offer_daysOff` INTEGER")
                db.execSQL("ALTER TABLE `ride` ADD COLUMN `offer_answer` TEXT")
            }
        }

        /** Ride Queues arrived: the videos each ride started with, in order. */
        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `ride_queue_entry` (
                        `rideId` INTEGER NOT NULL,
                        `position` INTEGER NOT NULL,
                        `videoId` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `channelTitle` TEXT NOT NULL,
                        `durationSeconds` INTEGER NOT NULL,
                        `live` INTEGER NOT NULL,
                        `fallbackChannel` INTEGER NOT NULL,
                        PRIMARY KEY(`rideId`, `position`),
                        FOREIGN KEY(`rideId`) REFERENCES `ride`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
            }
        }

        /** Ride Queues play on the TV: each ride keeps the YouTube playlist it wrote, until the next ride deletes it. */
        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `ride` ADD COLUMN `playlistId` TEXT")
            }
        }

        /** Watch Progress arrived: the furthest position seen per video, independent of rides. */
        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `watch_progress` (
                        `videoId` TEXT NOT NULL,
                        `furthestSeconds` INTEGER NOT NULL,
                        `durationSeconds` INTEGER NOT NULL,
                        `lastSeenAt` INTEGER NOT NULL,
                        PRIMARY KEY(`videoId`)
                    )
                    """.trimIndent(),
                )
            }
        }

        /** Migrations between schema versions, oldest first. */
        val MIGRATIONS = arrayOf(
            MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8,
        )

        const val REAL_FILE = "ride-hub.db"
        const val SANDBOX_FILE = "ride-hub-sandbox.db"

        fun open(
            context: Context,
            file: String,
            /** Keeps Room's queries on a test's virtual-time dispatcher; null in the app. */
            queryCoroutineContext: CoroutineContext? = null,
            /** Keep a copy of the file as it is before an upgrade migrates it; see [UpgradeCopy]. */
            copyBeforeUpgrade: Boolean = false,
        ): RideHubDatabase {
            if (copyBeforeUpgrade) UpgradeCopy.keepIfUpgrading(context, file)
            return Room.databaseBuilder(context, RideHubDatabase::class.java, file)
                .addMigrations(*MIGRATIONS)
                .apply { if (queryCoroutineContext != null) setQueryCoroutineContext(queryCoroutineContext) }
                .build()
        }
    }
}

internal class StorageConverters {
    @TypeConverter
    fun fromInstant(instant: Instant): Long = instant.toEpochMilli()

    @TypeConverter
    fun toInstant(epochMillis: Long): Instant = Instant.ofEpochMilli(epochMillis)

    /** Per-step numbers, comma-separated; a summary saved before Workouts existed has none. */
    @TypeConverter
    fun fromIntList(values: List<Int>): String = values.joinToString(",")

    @TypeConverter
    fun toIntList(text: String?): List<Int> =
        if (text.isNullOrEmpty()) emptyList() else text.split(",").map { it.toInt() }
}
