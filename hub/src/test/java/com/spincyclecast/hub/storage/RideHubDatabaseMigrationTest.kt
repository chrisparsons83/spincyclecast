package com.spincyclecast.hub.storage

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.Test
import kotlin.test.assertEquals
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
