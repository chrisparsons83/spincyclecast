package com.spincyclecast.hub.storage

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class RideDatabasesTest {

    private val dispatcher = StandardTestDispatcher()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val realFile = "test-real-${UUID.randomUUID()}.db"
    private val sandboxFile = "test-sandbox-${UUID.randomUUID()}.db"
    private val databases = RideDatabases(context, realFile, sandboxFile, dispatcher)

    @AfterTest
    fun tearDown() {
        databases.close()
        for (name in listOf(realFile, sandboxFile)) context.deleteDatabase(name)
    }

    @Test
    fun `resetting the Sandbox copies the real history with its Samples and pauses, and discards what was there`() =
        runTest(dispatcher) {
            val real = databases.real().rides()
            val rideId = real.insert(
                Ride(
                    startedAt = Instant.parse("2026-12-03T18:40:00Z"),
                    timeZone = "America/Los_Angeles",
                    mode = RideMode.FreeRide,
                    actualLengthSeconds = 2,
                    status = RideStatus.Complete,
                ),
            )
            real.insert(Sample(rideId, secondOffset = 0, watts = 100, cadenceRpm = 80.0, resistance = 20, heartRateBpm = 110))
            real.insert(Sample(rideId, secondOffset = 1, watts = 110, cadenceRpm = 81.0, resistance = 21, heartRateBpm = 111))
            real.insert(
                Pause(
                    rideId = rideId,
                    startedAt = Instant.parse("2026-12-03T18:41:00Z"),
                    endedAt = Instant.parse("2026-12-03T18:42:00Z"),
                ),
            )

            databases.resetSandbox()

            val sandbox = databases.sandbox().rides()
            assertEquals(real.allRides(), sandbox.allRides())
            assertEquals(real.samples(rideId), sandbox.samples(rideId))
            assertEquals(real.pauses(rideId), sandbox.pauses(rideId))

            val sandboxOnlyRide = sandbox.insert(
                Ride(startedAt = Instant.parse("2026-12-04T18:40:00Z"), timeZone = "UTC", mode = RideMode.FreeRide),
            )

            databases.resetSandbox()

            val reset = databases.sandbox().rides()
            assertEquals(listOf(rideId), reset.allRides().map { it.id })
            assertNull(reset.ride(sandboxOnlyRide), "the Sandbox's own rides are discarded")
        }

    @Test
    fun `the Sandbox's copy of the real rides keeps none of their YouTube playlists`() = runTest(dispatcher) {
        val real = databases.real().rides()
        val rideId = real.insert(
            Ride(
                startedAt = Instant.parse("2026-12-03T18:40:00Z"),
                timeZone = "UTC",
                mode = RideMode.FreeRide,
                status = RideStatus.Complete,
                playlistId = "PLreal",
            ),
        )

        databases.resetSandbox()

        assertNull(databases.sandbox().rides().ride(rideId)?.playlistId, "a Sandbox ride must never delete it")
        assertEquals("PLreal", real.ride(rideId)?.playlistId)
    }

    @Test
    fun `a fresh install seeds an empty Sandbox at the current schema`() = runTest(dispatcher) {
        databases.resetSandbox()

        val sandbox = databases.sandbox()
        assertEquals(emptyList(), sandbox.rides().allRides())
        assertEquals(RideHubDatabase.VERSION, sandbox.openHelper.writableDatabase.version)
    }
}
