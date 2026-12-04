package com.spincyclecast.hub

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.spincyclecast.hub.storage.RideHubDatabase
import com.spincyclecast.hub.storage.RideMode
import com.spincyclecast.hub.storage.RideStatus
import com.spincyclecast.hub.telemetry.SimulatedTelemetrySource
import com.spincyclecast.hub.telemetry.TestClock
import com.spincyclecast.hub.telemetry.TestWallClock
import com.spincyclecast.hub.telemetry.simulatedRide
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * If the Ride Hub dies mid-ride, nothing already recorded is lost: the next
 * launch finds the unfinished ride, offers to pick it up, and the rider can
 * resume it, end and save it, or discard it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class CrashRecoveryTest {

    private val dispatcher = StandardTestDispatcher()
    private val database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), RideHubDatabase::class.java)
        .setQueryCoroutineContext(dispatcher)
        .build()

    @AfterTest
    fun tearDown() {
        database.close()
        Dispatchers.resetMain()
    }

    @Test
    fun `a ride cut short by the app dying is offered back with where it stopped and kept`() = runTest(dispatcher) {
        Dispatchers.setMain(dispatcher)
        val clock = TestClock(testScheduler)
        val wallClock = TestWallClock(testScheduler)
        val script = simulatedRide { segment(10.minutes, watts = 150, cadenceRpm = 85.0, resistance = 30) }
        val dying = CoroutineScope(dispatcher + Job())
        val crashed = RideHub({ SimulatedTelemetrySource(script, clock) }, clock, wallClock, database.rides(), dying)
        crashed.startFreeRide(dying)
        runCurrent()
        advanceTimeBy(3.minutes)
        runCurrent()
        val rideId = assertIs<RideHubState.Riding>(crashed.state.value).ride.rideId

        dying.cancel() // the process dies mid-ride
        runCurrent()
        advanceTimeBy(2.minutes) // it is a while before the app is opened again

        val reopened = CoroutineScope(dispatcher + Job())
        val rideHub = RideHub({ SimulatedTelemetrySource(script, clock) }, clock, wallClock, database.rides(), reopened)
        val viewModel = RideHubViewModel(
            rideHub,
            startRideService = {},
            resumeRideService = {},
        )
        runCurrent()

        val offer = assertIs<RideHubState.ResumeOffer>(viewModel.state.value)
        assertEquals(rideId, offer.ride.rideId)
        assertEquals(RideMode.FreeRide, offer.ride.mode)
        assertEquals(180, offer.ride.secondsRidden)
        assertEquals(Instant.parse("2026-12-03T18:43:00Z"), offer.ride.stoppedAt)
        assertEquals("America/Los_Angeles", offer.ride.timeZone)

        // The unfinished ride is marked incomplete and kept with its Samples.
        val kept = assertNotNull(database.rides().ride(rideId))
        assertEquals(RideStatus.Incomplete, kept.status)
        assertEquals(180, database.rides().samples(rideId).size)

        // It has to be dealt with before a new ride can start over it.
        rideHub.startFreeRide(reopened)
        runCurrent()
        assertIs<RideHubState.ResumeOffer>(viewModel.state.value)
        assertEquals(listOf(rideId), database.rides().ridesWithStatus(RideStatus.Incomplete).map { it.id })
    }

    @Test
    fun `resuming records the missing time as a pause, leaves an empty gap and carries on recording`() = runTest(dispatcher) {
        Dispatchers.setMain(dispatcher)
        val clock = TestClock(testScheduler)
        val wallClock = TestWallClock(testScheduler)
        val script = simulatedRide { segment(10.minutes, watts = 150, cadenceRpm = 85.0, resistance = 30) }
        val dying = CoroutineScope(dispatcher + Job())
        val crashed = RideHub({ SimulatedTelemetrySource(script, clock) }, clock, wallClock, database.rides(), dying)
        crashed.startFreeRide(dying)
        runCurrent()
        advanceTimeBy(3.minutes)
        runCurrent()
        val rideId = assertIs<RideHubState.Riding>(crashed.state.value).ride.rideId
        dying.cancel()
        runCurrent()
        advanceTimeBy(2.minutes)

        val reopened = CoroutineScope(dispatcher + Job())
        val rideHub = RideHub({ SimulatedTelemetrySource(script, clock) }, clock, wallClock, database.rides(), reopened)
        val viewModel = RideHubViewModel(
            rideHub,
            startRideService = {},
            resumeRideService = { id -> reopened.launch { rideHub.resumeRide(id, reopened) } },
        )
        runCurrent()
        val offer = assertIs<RideHubState.ResumeOffer>(viewModel.state.value)
        assertEquals(180, offer.ride.secondsRidden)

        viewModel.resumeRide(offer.ride.rideId)
        runCurrent()

        val riding = assertIs<RideHubState.Riding>(viewModel.state.value)
        assertEquals(180, riding.ride.recorder.secondsRidden.value, "the ride picks up where it stopped")
        // The missing two minutes are one Pause; the ride clock rode through none of it.
        val pause = database.rides().pauses(rideId).single()
        assertEquals(Instant.parse("2026-12-03T18:43:00Z"), pause.startedAt)
        assertEquals(Instant.parse("2026-12-03T18:45:00Z"), pause.endedAt)

        advanceTimeBy(1.minutes)
        runCurrent()
        assertEquals(240, riding.ride.recorder.secondsRidden.value)
        // Nothing was invented for the gap: a second is still a second ridden.
        assertEquals((0 until 240).toList(), database.rides().samples(rideId).map { it.secondOffset })

        viewModel.endRide()
        runCurrent()
        val ended = assertIs<RideHubState.Ended>(viewModel.state.value)
        assertEquals(240, ended.summary.secondsRidden)
        // Four minutes at 150 W: the missing two minutes add no work.
        assertEquals(36.0, ended.summary.kilojoules, 1e-9)
    }

    @Test
    fun `a ride paused when the app died closes that pause and keeps recording on resume`() = runTest(dispatcher) {
        Dispatchers.setMain(dispatcher)
        val clock = TestClock(testScheduler)
        val wallClock = TestWallClock(testScheduler)
        val script = simulatedRide { segment(10.minutes, watts = 150, cadenceRpm = 85.0, resistance = 30) }
        val dying = CoroutineScope(dispatcher + Job())
        val crashed = RideHub({ SimulatedTelemetrySource(script, clock) }, clock, wallClock, database.rides(), dying)
        crashed.startFreeRide(dying)
        runCurrent()
        advanceTimeBy(2.minutes)
        runCurrent()
        val riding = assertIs<RideHubState.Riding>(crashed.state.value)
        riding.ride.pause()
        advanceTimeBy(30.seconds)
        runCurrent()
        val rideId = riding.ride.rideId

        dying.cancel()
        runCurrent()
        advanceTimeBy(2.minutes + 30.seconds)

        val reopened = CoroutineScope(dispatcher + Job())
        val rideHub = RideHub({ SimulatedTelemetrySource(script, clock) }, clock, wallClock, database.rides(), reopened)
        val viewModel = RideHubViewModel(
            rideHub,
            startRideService = {},
            resumeRideService = { id -> reopened.launch { rideHub.resumeRide(id, reopened) } },
        )
        runCurrent()
        val offer = assertIs<RideHubState.ResumeOffer>(viewModel.state.value)
        assertEquals(120, offer.ride.secondsRidden)
        assertEquals(Instant.parse("2026-12-03T18:42:00Z"), offer.ride.stoppedAt, "it stopped where it was paused")

        viewModel.resumeRide(rideId)
        runCurrent()
        assertEquals(Instant.parse("2026-12-03T18:45:00Z"), database.rides().pauses(rideId).single().endedAt)
        advanceTimeBy(1.minutes)
        runCurrent()

        val resumed = assertIs<RideHubState.Riding>(rideHub.state.value)
        assertEquals(180, resumed.ride.recorder.secondsRidden.value)
        assertEquals((0 until 180).toList(), database.rides().samples(rideId).map { it.secondOffset })

        viewModel.endRide()
        runCurrent()
        assertEquals(180, assertIs<RideHubState.Ended>(viewModel.state.value).summary.secondsRidden)
    }

    @Test
    fun `End and save from the resume dialog finalises the interrupted ride with its summary`() = runTest(dispatcher) {
        Dispatchers.setMain(dispatcher)
        val clock = TestClock(testScheduler)
        val wallClock = TestWallClock(testScheduler)
        val script = simulatedRide { segment(10.minutes, watts = 150, cadenceRpm = 85.0, resistance = 30) }
        val dying = CoroutineScope(dispatcher + Job())
        val crashed = RideHub({ SimulatedTelemetrySource(script, clock) }, clock, wallClock, database.rides(), dying)
        crashed.startFreeRide(dying)
        runCurrent()
        advanceTimeBy(3.minutes)
        runCurrent()
        val rideId = assertIs<RideHubState.Riding>(crashed.state.value).ride.rideId
        dying.cancel()
        runCurrent()
        advanceTimeBy(2.minutes)

        val reopened = CoroutineScope(dispatcher + Job())
        val viewModel = RideHubViewModel(
            RideHub({ SimulatedTelemetrySource(script, clock) }, clock, wallClock, database.rides(), reopened),
            startRideService = {},
            resumeRideService = {},
        )
        runCurrent()
        val offer = assertIs<RideHubState.ResumeOffer>(viewModel.state.value)

        viewModel.endIncompleteRide(offer.ride.rideId)
        runCurrent()

        val ended = assertIs<RideHubState.Ended>(viewModel.state.value)
        assertEquals(rideId, ended.rideId)
        assertEquals(180, ended.summary.secondsRidden)
        assertFalse(ended.offersDiscard, "the rider chose to save the ride")

        val saved = assertNotNull(database.rides().ride(rideId))
        assertEquals(RideStatus.Complete, saved.status)
        assertEquals(180, saved.actualLengthSeconds)
        assertEquals(ended.summary, saved.summary)
    }

    @Test
    fun `Discarding from the resume dialog deletes the interrupted ride with its Samples and pauses`() = runTest(dispatcher) {
        Dispatchers.setMain(dispatcher)
        val clock = TestClock(testScheduler)
        val wallClock = TestWallClock(testScheduler)
        val script = simulatedRide { segment(10.minutes, watts = 150, cadenceRpm = 85.0, resistance = 30) }
        val dying = CoroutineScope(dispatcher + Job())
        val crashed = RideHub({ SimulatedTelemetrySource(script, clock) }, clock, wallClock, database.rides(), dying)
        crashed.startFreeRide(dying)
        runCurrent()
        advanceTimeBy(3.minutes)
        runCurrent()
        val rideId = assertIs<RideHubState.Riding>(crashed.state.value).ride.rideId
        dying.cancel()
        runCurrent()
        advanceTimeBy(2.minutes)

        val reopened = CoroutineScope(dispatcher + Job())
        val viewModel = RideHubViewModel(
            RideHub({ SimulatedTelemetrySource(script, clock) }, clock, wallClock, database.rides(), reopened),
            startRideService = {},
            resumeRideService = {},
        )
        runCurrent()
        val offer = assertIs<RideHubState.ResumeOffer>(viewModel.state.value)

        viewModel.discardIncompleteRide(offer.ride.rideId)
        runCurrent()

        assertEquals(RideHubState.Start, viewModel.state.value)
        assertNull(database.rides().ride(rideId))
        assertEquals(emptyList(), database.rides().samples(rideId))
        assertEquals(emptyList(), database.rides().pauses(rideId))
    }
}
