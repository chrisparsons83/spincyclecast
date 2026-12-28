package com.spincyclecast.hub

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.spincyclecast.hub.ride.FakeAlerter
import com.spincyclecast.hub.ride.RideInProgress
import com.spincyclecast.hub.ride.RidePlan
import com.spincyclecast.hub.settings.HrBand
import com.spincyclecast.hub.storage.RideHubDatabase
import com.spincyclecast.hub.storage.RideMode
import com.spincyclecast.hub.storage.RideStatus
import com.spincyclecast.hub.storage.WorkoutFamily
import com.spincyclecast.hub.telemetry.SimulatedTelemetrySource
import com.spincyclecast.hub.telemetry.TestClock
import com.spincyclecast.hub.telemetry.TestWallClock
import com.spincyclecast.hub.telemetry.simulatedRide
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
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
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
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
    private val script = simulatedRide { segment(1.hours, watts = 150, cadenceRpm = 85.0, resistance = 30) }
    private val alerter = FakeAlerter()
    private val workout = RidePlan.Workout(WorkoutFamily.Endurance, lengthMinutes = 30, nudgeWatts = 0, shape = null)

    @AfterTest
    fun tearDown() {
        database.close()
        Dispatchers.resetMain()
    }

    private fun TestScope.newRideHub(scope: CoroutineScope): RideHub {
        val clock = TestClock(testScheduler)
        return RideHub(
            { SimulatedTelemetrySource(script, clock) }, clock, TestWallClock(testScheduler), database.rides(), scope,
            alerter, steadyWatts = { 125 },
        )
    }

    /**
     * Records all of a 30-minute Workout with no Ride Hub to end it, as when
     * the app dies between the last Sample and the save. Returns the ride's id.
     */
    private suspend fun TestScope.crashBeforeSaving(): Long {
        Dispatchers.setMain(dispatcher)
        val dying = CoroutineScope(dispatcher + Job())
        val clock = TestClock(testScheduler)
        val ride = RideInProgress.startWorkout(
            workout, 125, HrBand.Default, SimulatedTelemetrySource(script, clock), clock,
            TestWallClock(testScheduler), database.rides(), dying,
        )
        advanceTimeBy(31.minutes)
        runCurrent()
        dying.cancel()
        advanceTimeBy(2.days)
        runCurrent()
        return ride.rideId
    }

    /**
     * Rides a Free Ride for [ridden], pauses it for [paused] if that is set,
     * then kills the process and lets [dead] pass before the app is reopened.
     * Returns the ride's id.
     */
    private suspend fun TestScope.crashMidRide(
        ridden: Duration,
        dead: Duration,
        paused: Duration? = null,
        plan: RidePlan = RidePlan.FreeRide,
    ): Long {
        Dispatchers.setMain(dispatcher)
        val dying = CoroutineScope(dispatcher + Job())
        val crashed = newRideHub(dying)
        crashed.startRide(plan, dying)
        runCurrent()
        advanceTimeBy(ridden)
        runCurrent()
        val riding = assertIs<RideHubState.Riding>(crashed.state.value)
        if (paused != null) {
            riding.ride.pause()
            advanceTimeBy(paused)
            runCurrent()
        }
        dying.cancel() // the process dies mid-ride
        runCurrent()
        advanceTimeBy(dead) // it is a while before the app is opened again
        return riding.ride.rideId
    }

    /** Opens the app again, with the ride service picking rides up in [reopened]. */
    private fun TestScope.reopen(reopened: CoroutineScope): Pair<RideHub, RideHubViewModel> {
        val rideHub = newRideHub(reopened)
        val viewModel = RideHubViewModel(
            MutableStateFlow(rideHub),
            startRideService = { _, _ -> },
            resumeRideService = { id -> reopened.launch { rideHub.resumeRide(id, reopened) } },
        )
        runCurrent()
        return rideHub to viewModel
    }

    @Test
    fun `a ride cut short by the app dying is offered back with where it stopped and kept`() = runTest(dispatcher) {
        val rideId = crashMidRide(ridden = 3.minutes, dead = 2.minutes)
        val reopened = CoroutineScope(dispatcher + Job())
        val (rideHub, viewModel) = reopen(reopened)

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
        rideHub.startRide(RidePlan.FreeRide, reopened)
        runCurrent()
        assertIs<RideHubState.ResumeOffer>(viewModel.state.value)
        assertEquals(listOf(rideId), database.rides().ridesWithStatus(RideStatus.Incomplete).map { it.id })
    }

    @Test
    fun `resuming records the missing time as a pause, leaves an empty gap and carries on recording`() = runTest(dispatcher) {
        val rideId = crashMidRide(ridden = 3.minutes, dead = 2.minutes)
        val (_, viewModel) = reopen(CoroutineScope(dispatcher + Job()))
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
        val rideId = crashMidRide(ridden = 2.minutes, paused = 30.seconds, dead = 2.minutes + 30.seconds)
        val (rideHub, viewModel) = reopen(CoroutineScope(dispatcher + Job()))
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
        val rideId = crashMidRide(ridden = 3.minutes, dead = 2.minutes)
        val (_, viewModel) = reopen(CoroutineScope(dispatcher + Job()))
        val offer = assertIs<RideHubState.ResumeOffer>(viewModel.state.value)

        viewModel.endIncompleteRide(offer.ride.rideId)
        runCurrent()

        val ended = assertIs<RideHubState.Ended>(viewModel.state.value)
        assertEquals(rideId, ended.rideId)
        assertEquals(180, ended.summary.secondsRidden)
        assertEquals(List(180) { 150 }, ended.traces.watts)
        assertFalse(ended.offersDiscard, "the rider chose to save the ride")

        val saved = assertNotNull(database.rides().ride(rideId))
        assertEquals(RideStatus.Complete, saved.status)
        assertEquals(180, saved.actualLengthSeconds)
        assertEquals(ended.summary, saved.summary)
        assertEquals(emptyList(), database.rides().pauses(rideId), "the missing time is not stored as a pause")
    }

    @Test
    fun `End and save of a ride paused when the app died ends it where it stopped`() = runTest(dispatcher) {
        val rideId = crashMidRide(ridden = 2.minutes, paused = 30.seconds, dead = 2.days)
        val (_, viewModel) = reopen(CoroutineScope(dispatcher + Job()))

        viewModel.endIncompleteRide(rideId)
        runCurrent()

        val pause = database.rides().pauses(rideId).single()
        assertEquals(Instant.parse("2026-12-03T18:42:00Z"), pause.startedAt)
        assertEquals(pause.startedAt, pause.endedAt, "the pause does not run on through the days the app was closed")
        assertEquals(120, assertIs<RideHubState.Ended>(viewModel.state.value).summary.secondsRidden)
    }

    @Test
    fun `Discarding from the resume dialog deletes the interrupted ride with its Samples and pauses`() = runTest(dispatcher) {
        val rideId = crashMidRide(ridden = 3.minutes, paused = 30.seconds, dead = 2.minutes)
        val (_, viewModel) = reopen(CoroutineScope(dispatcher + Job()))
        val offer = assertIs<RideHubState.ResumeOffer>(viewModel.state.value)
        assertEquals(1, database.rides().pauses(rideId).size)

        viewModel.discardIncompleteRide(offer.ride.rideId)
        runCurrent()

        assertEquals(RideHubState.Start, viewModel.state.value)
        assertNull(database.rides().ride(rideId))
        assertEquals(emptyList(), database.rides().samples(rideId))
        assertEquals(emptyList(), database.rides().pauses(rideId))
    }

    @Test
    fun `a resumed Workout ends itself at its original Planned Length`() = runTest(dispatcher) {
        val rideId = crashMidRide(ridden = 29.minutes, dead = 2.minutes, plan = workout)
        val reopened = CoroutineScope(dispatcher + Job())
        val (_, viewModel) = reopen(reopened)
        assertIs<RideHubState.ResumeOffer>(viewModel.state.value)

        viewModel.resumeRide(rideId)
        runCurrent()
        advanceTimeBy(1.minutes - 1.seconds)
        runCurrent()
        assertIs<RideHubState.Riding>(viewModel.state.value)
        advanceTimeBy(1.seconds)
        runCurrent()

        assertEquals(1800, assertIs<RideHubState.Ended>(viewModel.state.value).summary.secondsRidden)
        assertEquals((0 until 1800).toList(), database.rides().samples(rideId).map { it.secondOffset })
        assertEquals(1, alerter.plannedLengthAlerts)
        reopened.cancel()
    }

    @Test
    fun `a Workout recorded to its full length but not saved goes straight to its summary`() = runTest(dispatcher) {
        val rideId = crashBeforeSaving()
        assertEquals(RideStatus.Incomplete, database.rides().ride(rideId)?.status)

        val (_, viewModel) = reopen(CoroutineScope(dispatcher + Job()))

        val ended = assertIs<RideHubState.Ended>(viewModel.state.value)
        assertEquals(rideId, ended.rideId)
        assertEquals(1800, ended.summary.secondsRidden)
        assertEquals(List(1800) { 150 }, ended.traces.watts, "the summary has the ride's watts to chart")
        assertEquals(List<Int?>(1800) { null }, ended.traces.heartRates)
        assertEquals(emptyList(), ended.traces.signalLostGaps, "a strap that never reported was never worn")
        assertEquals(HrBand.Default, ended.traces.hrBand)
        assertFalse(ended.offersDiscard, "the rider rode it all")
        val saved = assertNotNull(database.rides().ride(rideId))
        assertEquals(RideStatus.Complete, saved.status)
        assertEquals(1800, saved.actualLengthSeconds)
        assertEquals(0, alerter.plannedLengthAlerts)
    }

    @Test
    fun `a Workout found recorded to its full length as a ride starts is saved in its place`() = runTest(dispatcher) {
        Dispatchers.setMain(dispatcher)
        val reopened = CoroutineScope(dispatcher + Job())
        val (rideHub, viewModel) = reopen(reopened)
        val rideId = crashBeforeSaving()

        rideHub.startRide(RidePlan.FreeRide, reopened)
        runCurrent()

        assertEquals(rideId, assertIs<RideHubState.Ended>(viewModel.state.value).rideId)
        assertEquals(listOf(rideId), database.rides().ridesWithStatus(RideStatus.Complete).map { it.id })
        assertEquals(emptyList(), database.rides().ridesWithStatus(RideStatus.Incomplete), "no new ride started")
        assertEquals(0, alerter.plannedLengthAlerts)
        reopened.cancel()
    }
}
