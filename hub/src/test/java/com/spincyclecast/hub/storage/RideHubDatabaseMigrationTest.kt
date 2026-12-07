package com.spincyclecast.hub.storage

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Every exported schema version (`hub/schemas`) must migrate to the current
 * one, and Room must open the result: app upgrades never wipe history.
 */
@RunWith(RobolectricTestRunner::class)
class RideHubDatabaseMigrationTest {

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), RideHubDatabase::class.java)

    private val exportedVersions: List<Int> =
        InstrumentationRegistry.getInstrumentation().context.assets
            .list(RideHubDatabase::class.java.canonicalName!!).orEmpty()
            .map { it.removeSuffix(".json").toInt() }
            .sorted()

    private val currentVersion = RideHubDatabase.VERSION

    @Test
    fun `the current schema version is exported`() {
        assertEquals(currentVersion, exportedVersions.lastOrNull())
        assertEquals((1..currentVersion).toList(), exportedVersions, "every version from 1 is in the schema history")
    }

    @Test
    fun `the real database and the Sandbox both migrate to the current version`() {
        val realFile = "migration-real-${UUID.randomUUID()}.db"
        val sandboxFile = "migration-sandbox-${UUID.randomUUID()}.db"
        helper.createDatabase(realFile, 1).close()
        helper.createDatabase(sandboxFile, 1).close()
        val databases = RideDatabases(
            ApplicationProvider.getApplicationContext(),
            realFile = realFile,
            sandboxFile = sandboxFile,
        )

        try {
            assertEquals(currentVersion, databases.real().openHelper.writableDatabase.version)
            assertEquals(currentVersion, databases.sandbox().openHelper.writableDatabase.version)
        } finally {
            databases.close()
            ApplicationProvider.getApplicationContext<android.content.Context>().deleteDatabase(realFile)
            ApplicationProvider.getApplicationContext<android.content.Context>().deleteDatabase(sandboxFile)
        }
    }

    @Test
    fun `before upgrading the real database the app copies the old file, rides and all, and never copies the Sandbox`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val realFile = "upgrade-real-${UUID.randomUUID()}.db"
        val sandboxFile = "upgrade-sandbox-${UUID.randomUUID()}.db"
        for (file in listOf(realFile, sandboxFile)) {
            helper.createDatabase(file, 1).apply {
                execSQL("INSERT INTO ride (startedAt, timeZone, mode, status) VALUES (1000, 'UTC', 'FreeRide', 'Complete')")
                close()
            }
        }
        val databases = RideDatabases(context, realFile, sandboxFile)

        try {
            databases.real()
            databases.sandbox()
            databases.real().openHelper.writableDatabase
            databases.sandbox().openHelper.writableDatabase

            val copy = context.getDatabasePath("$realFile.v1.bak")
            assertTrue(copy.exists(), "the old real database is copied before it is migrated")
            SQLiteDatabase.openDatabase(copy.path, null, SQLiteDatabase.OPEN_READONLY).use { old ->
                assertEquals(1, old.version, "the copy is the file as it was, not migrated")
                old.rawQuery("SELECT COUNT(*) FROM ride", null).use {
                    it.moveToFirst()
                    assertEquals(1, it.getInt(0))
                }
            }
            assertEquals(currentVersion, databases.real().openHelper.writableDatabase.version)
            assertFalse(context.getDatabasePath("$sandboxFile.v1.bak").exists(), "the Sandbox is throwaway")
        } finally {
            databases.close()
            for (name in context.databaseList().filter { it.startsWith(realFile) || it.startsWith(sandboxFile) }) context.deleteDatabase(name)
        }
    }

    @Test
    fun `a current database is not copied on open`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val realFile = "current-real-${UUID.randomUUID()}.db"
        val databases = RideDatabases(context, realFile = realFile)

        try {
            databases.real().openHelper.writableDatabase.close()
            databases.close()
            databases.real().openHelper.writableDatabase

            assertEquals(emptyList(), context.databaseList().filter { it.startsWith(realFile) && it.endsWith(".bak") })
        } finally {
            databases.close()
            for (name in context.databaseList().filter { it.startsWith(realFile) }) context.deleteDatabase(name)
        }
    }

    @Test
    fun `every exported schema version migrates to the current one and Room opens it`() {
        assertTrue(exportedVersions.isNotEmpty(), "no exported schemas found in the test assets")
        for (version in exportedVersions) {
            val name = "migration-from-$version.db"
            helper.createDatabase(name, version).close()

            helper.runMigrationsAndValidate(name, currentVersion, true, *RideHubDatabase.MIGRATIONS).close()

            val database = Room.databaseBuilder(ApplicationProvider.getApplicationContext(), RideHubDatabase::class.java, name)
                .addMigrations(*RideHubDatabase.MIGRATIONS)
                .build()
            database.openHelper.writableDatabase
            database.close()
        }
    }
}
