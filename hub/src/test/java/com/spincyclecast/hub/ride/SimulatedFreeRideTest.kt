package com.spincyclecast.hub.ride

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.spincyclecast.hub.storage.Ride
import com.spincyclecast.hub.storage.RideHubDatabase
import com.spincyclecast.hub.storage.RideMode
import com.spincyclecast.hub.storage.RideStatus
import com.spincyclecast.hub.telemetry.SimulatedTelemetrySource
import com.spincyclecast.hub.telemetry.TestClock
import com.spincyclecast.hub.telemetry.TestWallClock
import com.spincyclecast.hub.telemetry.simulatedRide
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class SimulatedFreeRideTest {

    private val dispatcher = StandardTestDispatcher()
    private val database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), RideHubDatabase::class.java)
        .setQueryCoroutineContext(dispatcher)
        .build()
    private val wallClock = Clock.fixed(Instant.parse("2026-12-03T18:40:00Z"), ZoneId.of("America/Los_Angeles"))

    @AfterTest
    fun closeDatabase() = database.close()

    @Test
    fun `a simulated Free Ride is recorded a Sample a second and summarised when it ends`() = runTest(dispatcher) {
        val script = simulatedRide {
            segment(2.minutes, watts = 100, cadenceRpm = 80.0, resistance = 20, heartRateBpm = 110)
            segment(1.minutes, watts = 200, cadenceRpm = 95.0, resistance = 40, heartRateBpm = 140)
            segment(1.minutes, watts = 150, cadenceRpm = 85.0, resistance = 30, heartRateBpm = 125)
        }
        val clock = TestClock(testScheduler)

        val ride = RideInProgress.startFreeRide(
            SimulatedTelemetrySource(script, clock), clock, wallClock, database.rides(), backgroundScope,
        )
        advanceTimeBy(3.minutes)
        runCurrent()
        val summary = ride.end()

        val samples = database.rides().samples(ride.rideId)
        assertEquals((0 until 180).toList(), samples.map { it.secondOffset })
        assertEquals(List(120) { 100 } + List(60) { 200 }, samples.map { it.watts })
        assertEquals(List(120) { 110 } + List(60) { 140 }, samples.map { it.heartRateBpm })
        assertEquals(List(120) { 20 } + List(60) { 40 }, samples.map { it.resistance })
        assertEquals(List(120) { 80.0 } + List(60) { 95.0 }, samples.map { it.cadenceRpm })

        // 120 s at 100 W + 60 s at 200 W = 24 kJ
        assertEquals(180, summary.secondsRidden)
        assertEquals(24.0, summary.kilojoules, 1e-9)
        assertEquals(23.901, summary.kilocalories, 0.001)
        assertEquals(133.333, summary.averageWatts!!, 0.001)
        assertEquals(200, summary.peakWatts)
        assertEquals(120.0, summary.averageHeartRateBpm)
        assertEquals(140, summary.maxHeartRateBpm)
        assertEquals(85.0, summary.averageCadenceRpm)

        assertEquals(
            Ride(
                id = ride.rideId,
                startedAt = Instant.parse("2026-12-03T18:40:00Z"),
                timeZone = "America/Los_Angeles",
                mode = RideMode.FreeRide,
                actualLengthSeconds = 180,
                status = RideStatus.Complete,
                summary = summary,
            ),
            database.rides().ride(ride.rideId),
        )
    }

    @Test
    fun `no Samples are recorded after the ride ends`() = runTest(dispatcher) {
        val script = simulatedRide { segment(5.minutes, watts = 150, cadenceRpm = 85.0, resistance = 30) }
        val clock = TestClock(testScheduler)
        val ride = RideInProgress.startFreeRide(
            SimulatedTelemetrySource(script, clock), clock, wallClock, database.rides(), backgroundScope,
        )
        advanceTimeBy(1.minutes)
        runCurrent()

        ride.end()
        advanceTimeBy(1.minutes)
        runCurrent()

        assertEquals(60, database.rides().samples(ride.rideId).size)
    }

    @Test
    fun `pausing stops the ride clock and writes no Samples, and the pause is stored as a start and end pair`() = runTest(dispatcher) {
        val script = simulatedRide { segment(10.minutes, watts = 150, cadenceRpm = 85.0, resistance = 30) }
        val clock = TestClock(testScheduler)
        val wallClock = TestWallClock(testScheduler)
        val ride = RideInProgress.startFreeRide(
            SimulatedTelemetrySource(script, clock), clock, wallClock, database.rides(), backgroundScope,
        )

        advanceTimeBy(2.minutes)
        runCurrent()
        ride.pause()
        advanceTimeBy(5.minutes)
        runCurrent()

        assertEquals(120, ride.recorder.secondsRidden.value)
        assertEquals((0 until 120).toList(), database.rides().samples(ride.rideId).map { it.secondOffset })

        ride.resume()
        advanceTimeBy(1.minutes)
        runCurrent()
        val summary = ride.end()

        assertEquals(180, summary.secondsRidden)
        assertEquals((0 until 180).toList(), database.rides().samples(ride.rideId).map { it.secondOffset })
        val pause = database.rides().pauses(ride.rideId).single()
        assertEquals(Instant.parse("2026-12-03T18:42:00Z"), pause.startedAt)
        assertEquals(Instant.parse("2026-12-03T18:47:00Z"), pause.endedAt)
    }

    @Test
    fun `a bike Signal Lost auto-pauses as a normal Pause and resumes when the bike returns`() = runTest(dispatcher) {
        val script = simulatedRide {
            segment(10.seconds, watts = 150, cadenceRpm = 85.0, resistance = 30, heartRateBpm = 120)
            segment(20.seconds, watts = null, cadenceRpm = 0.0, resistance = 0, heartRateBpm = 120)
            segment(10.seconds, watts = 150, cadenceRpm = 85.0, resistance = 30, heartRateBpm = 120)
        }
        val clock = TestClock(testScheduler)
        val wallClock = TestWallClock(testScheduler)
        val ride = RideInProgress.startFreeRide(
            SimulatedTelemetrySource(script, clock), clock, wallClock, database.rides(), backgroundScope,
        )

        advanceTimeBy(25.seconds)
        runCurrent()

        assertTrue(ride.recorder.paused.value)
        assertTrue(ride.recorder.signal.value.autoPaused)
        assertEquals(null, database.rides().samples(ride.rideId).single { it.secondOffset == 15 }.watts)
        val pause = database.rides().pauses(ride.rideId).single()
        assertNull(pause.endedAt)
        assertTrue(pause.startedAt > Instant.parse("2026-12-03T18:40:20Z"))

        advanceTimeBy(6.seconds)
        runCurrent()

        assertFalse(ride.recorder.paused.value)
        assertFalse(ride.recorder.signal.value.autoPaused)
        assertNotNull(database.rides().pauses(ride.rideId).single().endedAt)
        val summary = ride.end()
        assertTrue(summary.secondsRidden in 22..25, "only the ridden seconds count")
        assertEquals(10, summary.estimatedSeconds, "the 10 s Signal Lost gap before the auto-pause is estimated")
    }

    @Test
    fun `ending while paused closes the pause at the moment the ride ended`() = runTest(dispatcher) {
        val script = simulatedRide { segment(5.minutes, watts = 150, cadenceRpm = 85.0, resistance = 30) }
        val clock = TestClock(testScheduler)
        val wallClock = TestWallClock(testScheduler)
        val ride = RideInProgress.startFreeRide(
            SimulatedTelemetrySource(script, clock), clock, wallClock, database.rides(), backgroundScope,
        )

        advanceTimeBy(2.minutes)
        runCurrent()
        ride.pause()
        advanceTimeBy(1.minutes)
        runCurrent()
        val summary = ride.end()

        assertEquals(120, summary.secondsRidden)
        val pause = database.rides().pauses(ride.rideId).single()
        assertEquals(Instant.parse("2026-12-03T18:42:00Z"), pause.startedAt)
        assertEquals(Instant.parse("2026-12-03T18:43:00Z"), pause.endedAt)
    }
}
