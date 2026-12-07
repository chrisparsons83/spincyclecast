package com.spincyclecast.hub.backup

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.spincyclecast.hub.settings.DefaultLengths
import com.spincyclecast.hub.settings.FallbackChannel
import com.spincyclecast.hub.settings.HrBand
import com.spincyclecast.hub.settings.MemoryRiderSettings
import com.spincyclecast.hub.settings.RememberedBike
import com.spincyclecast.hub.settings.RememberedStrap
import com.spincyclecast.hub.storage.Pause
import com.spincyclecast.hub.storage.Ride
import com.spincyclecast.hub.storage.RideDatabases
import com.spincyclecast.hub.storage.RideHubDatabase
import com.spincyclecast.hub.storage.RideMode
import com.spincyclecast.hub.storage.RideStatus
import com.spincyclecast.hub.storage.Sample
import com.spincyclecast.hub.storage.SteadyWattsChange
import com.spincyclecast.hub.storage.SteadyWattsChangeReason
import com.spincyclecast.shared.OverlaySide
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class BackupsTest {

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), RideHubDatabase::class.java)

    private val dispatcher = StandardTestDispatcher()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val realFile = "test-real-${UUID.randomUUID()}.db"
    private val sandboxFile = "test-sandbox-${UUID.randomUUID()}.db"
    private val databases = RideDatabases(context, realFile, sandboxFile, dispatcher)
    private val settings = MemoryRiderSettings()
    private val backups = Backups(databases, settings, dispatcher)

    @AfterTest
    fun tearDown() {
        databases.close()
        for (name in context.databaseList().filter { it.startsWith("test-") || it.startsWith("ride-hub-incoming") }) {
            context.deleteDatabase(name)
        }
    }

    private suspend fun rideHistory(): RiderHistory {
        val rides = databases.real().rides()
        val all = rides.allRides()
        return RiderHistory(
            rides = all,
            samples = all.associate { it.id to rides.samples(it.id) },
            pauses = all.associate { it.id to rides.pauses(it.id) },
            steadyWatts = databases.real().steadyWatts().latest(),
        )
    }

    private data class RiderHistory(
        val rides: List<Ride>,
        val samples: Map<Long, List<Sample>>,
        val pauses: Map<Long, List<Pause>>,
        val steadyWatts: SteadyWattsChange?,
    )

    private suspend fun recordARide(startedAt: String = "2026-12-03T18:40:00Z"): Long {
        val rides = databases.real().rides()
        val rideId = rides.insert(
            Ride(
                startedAt = Instant.parse(startedAt),
                timeZone = "America/Los_Angeles",
                mode = RideMode.FreeRide,
                actualLengthSeconds = 2,
                status = RideStatus.Complete,
            ),
        )
        rides.insert(Sample(rideId, secondOffset = 0, watts = 100, cadenceRpm = 80.0, resistance = 20, heartRateBpm = 110))
        rides.insert(Sample(rideId, secondOffset = 1, watts = 110, cadenceRpm = 81.0, resistance = 21, heartRateBpm = 111))
        rides.insert(Pause(rideId = rideId, startedAt = Instant.parse("2026-12-03T18:41:00Z"), endedAt = Instant.parse("2026-12-03T18:42:00Z")))
        return rideId
    }

    private suspend fun settleSettings() {
        settings.setEnduranceHrBand(HrBand(115, 125))
        settings.setDefaultLengths(DefaultLengths(enduranceMinutes = 50, otherMinutes = 40))
        settings.setLastOverlaySide(OverlaySide.Top)
        settings.setRememberedBike(RememberedBike("C4:7F:51:00:12:34", "ICSE"))
        settings.setRememberedStrap(RememberedStrap("E8:11:22:33:44:55", "R+2.0 2204"))
        settings.setFallbackChannel(FallbackChannel("UCbbc", "BBC News"))
        settings.setBikeSetupDone()
    }

    private suspend fun export(): ByteArray = ByteArrayOutputStream().also { backups.export(it) }.toByteArray()

    @Test
    fun `restoring an export brings back every ride, Sample, pause, the Steady Watts log and the settings, and drops what came after`() =
        runTest(dispatcher) {
            recordARide()
            databases.real().steadyWatts()
                .insert(SteadyWattsChange(changedAt = Instant.parse("2026-12-01T18:00:00Z"), oldWatts = null, newWatts = 140, reason = SteadyWattsChangeReason.Initial))
            settleSettings()
            val before = rideHistory()
            val backup = export()

            // Life goes on after the backup: another ride, a new Steady Watts, other settings.
            recordARide(startedAt = "2026-12-05T18:40:00Z")
            databases.real().steadyWatts()
                .insert(SteadyWattsChange(changedAt = Instant.parse("2026-12-05T18:00:00Z"), oldWatts = 140, newWatts = 150, reason = SteadyWattsChangeReason.ManualEdit))
            settings.setEnduranceHrBand(HrBand(100, 110))
            settings.setFallbackChannel(null)
            settings.setRememberedBike(null)
            settings.setLastOverlaySide(OverlaySide.Left)

            backups.restore(ByteArrayInputStream(backup))

            assertEquals(before, rideHistory())
            assertEquals(HrBand(115, 125), settings.enduranceHrBand.first())
            assertEquals(DefaultLengths(50, 40), settings.defaultLengths.first())
            assertEquals(OverlaySide.Top, settings.lastOverlaySide.first())
            assertEquals(RememberedBike("C4:7F:51:00:12:34", "ICSE"), settings.rememberedBike.first())
            assertEquals(RememberedStrap("E8:11:22:33:44:55", "R+2.0 2204"), settings.rememberedStrap.first())
            assertEquals(FallbackChannel("UCbbc", "BBC News"), settings.fallbackChannel.first())
            assertTrue(settings.bikeSetupDone.first())
        }

    @Test
    fun `an export is a zip of the real database file and a JSON dump of the settings, and nothing from the Sandbox`() =
        runTest(dispatcher) {
            val realRide = recordARide()
            databases.resetSandbox()
            databases.sandbox().rides().insert(
                Ride(startedAt = Instant.parse("2026-12-04T18:40:00Z"), timeZone = "UTC", mode = RideMode.FreeRide),
            )
            settleSettings()

            val entries = mutableMapOf<String, ByteArray>()
            ZipInputStream(ByteArrayInputStream(export())).use { zip ->
                generateSequence { zip.nextEntry }.forEach { entries[it.name] = zip.readBytes() }
            }

            assertEquals(setOf("ride-hub.db", "settings.json"), entries.keys)
            val sqliteHeader = "SQLite format 3\u0000".toByteArray(Charsets.ISO_8859_1)
            assertEquals(sqliteHeader.toList(), entries.getValue("ride-hub.db").take(16))
            val settingsJson = entries.getValue("settings.json").decodeToString()
            assertTrue("ICSE" in settingsJson && "BBC News" in settingsJson, settingsJson)

            // The zip's database holds exactly the real history: restoring it on a clean slate shows the real ride only.
            databases.close()
            context.deleteDatabase(realFile)
            context.deleteDatabase(sandboxFile)
            backups.restore(ByteArrayInputStream(export0(entries)))
            assertEquals(listOf(realRide), databases.real().rides().allRides().map { it.id })
        }

    private fun export0(entries: Map<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, bytes) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    @Test
    fun `restoring leaves the Sandbox to be seeded afresh from the restored history`() = runTest(dispatcher) {
        recordARide()
        val backup = export()
        databases.resetSandbox()
        databases.sandbox().rides().insert(
            Ride(startedAt = Instant.parse("2026-12-04T18:40:00Z"), timeZone = "UTC", mode = RideMode.FreeRide),
        )

        backups.restore(ByteArrayInputStream(backup))

        assertFalse(databases.sandboxExists(), "a Sandbox seeded from the old history would be stale")
    }

    @Test
    fun `a zip that is not a usable backup is refused and leaves the history and settings untouched`() = runTest(dispatcher) {
        val rideId = recordARide()
        settleSettings()
        val validBackup = export()

        val noDatabase = export0(mapOf("settings.json" to "{}".toByteArray()))
        val noSettings = export0(mapOf("ride-hub.db" to validBackup.databaseEntry()))
        val notADatabase = export0(mapOf("ride-hub.db" to "definitely not sqlite".toByteArray(), "settings.json" to "{}".toByteArray()))
        val brokenSettings = export0(mapOf("ride-hub.db" to validBackup.databaseEntry(), "settings.json" to "not json".toByteArray()))
        val fromANewerApp = export0(
            mapOf(
                "ride-hub.db" to validBackup.databaseEntry().also { setUserVersion(it, RideHubDatabase.VERSION + 1) },
                "settings.json" to "{}".toByteArray(),
            ),
        )

        for ((what, bytes) in mapOf(
            "no database" to noDatabase,
            "no settings" to noSettings,
            "not a database" to notADatabase,
            "unreadable settings" to brokenSettings,
            "newer schema" to fromANewerApp,
            "not a zip" to "plain text".toByteArray(),
        )) {
            assertFailsWith<BackupException>(what) { backups.restore(ByteArrayInputStream(bytes)) }
        }

        assertEquals(listOf(rideId), databases.real().rides().allRides().map { it.id })
        assertEquals(HrBand(115, 125), settings.enduranceHrBand.first())
    }

    @Test
    fun `restoring a backup made on an older schema upgrades it`() = runTest(dispatcher) {
        val oldFile = "test-old-${UUID.randomUUID()}.db"
        helper.createDatabase(oldFile, 1).apply {
            execSQL("INSERT INTO ride (startedAt, timeZone, mode, status) VALUES (1000, 'UTC', 'FreeRide', 'Complete')")
            close()
        }
        val oldBytes = context.getDatabasePath(oldFile).readBytes()
        val zip = export0(mapOf("ride-hub.db" to oldBytes, "settings.json" to "{}".toByteArray()))
        recordARide()

        backups.restore(ByteArrayInputStream(zip))

        assertEquals(RideHubDatabase.VERSION, databases.real().openHelper.writableDatabase.version)
        assertEquals(listOf(1L), databases.real().rides().allRides().map { it.id })
        // Settings the backup does not mention come back as the defaults.
        assertEquals(HrBand.Default, settings.enduranceHrBand.first())
    }

    @Test
    fun `the history a restore replaces is kept beside the database, once`() = runTest(dispatcher) {
        val first = recordARide()
        val backup = export()
        recordARide(startedAt = "2026-12-05T18:40:00Z")

        backups.restore(ByteArrayInputStream(backup))

        val kept = context.getDatabasePath("$realFile.before-restore.bak")
        assertTrue(kept.exists())
        SQLiteDatabase.openDatabase(kept.path, null, SQLiteDatabase.OPEN_READONLY).use { database ->
            database.rawQuery("SELECT COUNT(*) FROM ride", null).use {
                it.moveToFirst()
                assertEquals(2, it.getInt(0), "both rides: the restore replaced the later history")
            }
        }
        assertEquals(listOf(first), databases.real().rides().allRides().map { it.id })
    }

    private fun ByteArray.databaseEntry(): ByteArray =
        ZipInputStream(ByteArrayInputStream(this)).use { zip ->
            generateSequence { zip.nextEntry }.first { it.name == "ride-hub.db" }.let { zip.readBytes() }
        }

    /** The SQLite header keeps `user_version` at byte 60, big-endian. */
    private fun setUserVersion(database: ByteArray, version: Int) {
        for (i in 0..3) database[60 + i] = (version shr (8 * (3 - i))).toByte()
    }
}
