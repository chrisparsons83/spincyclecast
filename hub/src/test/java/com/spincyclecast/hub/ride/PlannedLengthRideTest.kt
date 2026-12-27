package com.spincyclecast.hub.ride

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.spincyclecast.hub.RideHub
import com.spincyclecast.hub.RideHubState
import com.spincyclecast.hub.storage.RideHubDatabase
import com.spincyclecast.hub.storage.RideStatus
import com.spincyclecast.hub.storage.WorkoutFamily
import com.spincyclecast.hub.telemetry.MonotonicClock
import com.spincyclecast.hub.telemetry.SimulatedRide
import com.spincyclecast.hub.telemetry.SimulatedTelemetrySource
import com.spincyclecast.hub.telemetry.TelemetryDevice
import com.spincyclecast.hub.telemetry.TestClock
import com.spincyclecast.hub.telemetry.TestWallClock
import com.spincyclecast.hub.telemetry.simulatedRide
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** Whole rides to and past a Workout's Planned Length, where the ride ends itself. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class PlannedLengthRideTest {

    private val dispatcher = StandardTestDispatcher()
    private val database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), RideHubDatabase::class.java)
        .setQueryCoroutineContext(dispatcher)
        .build()

    @AfterTest
    fun closeDatabase() = database.close()

    private val workout = RidePlan.Workout(WorkoutFamily.Endurance, lengthMinutes = 30, nudgeWatts = 0, shape = null)

    private val steady = simulatedRide { segment(2.hours, watts = 130, cadenceRpm = 85.0, resistance = 30) }

    private class RecordingAlerter(private val failing: Boolean = false) : RideAlerter {
        var finishes = 0
        val signalLosses = mutableListOf<Set<TelemetryDevice>>()

        override fun signalLost(devices: Set<TelemetryDevice>) {
            signalLosses += devices
        }

        override fun rideFinished() {
            finishes++
            if (failing) error("no vibrator")
        }
    }

    private val alerter = RecordingAlerter()

    private suspend fun TestScope.start(
        plan: RidePlan = workout,
        script: SimulatedRide = steady,
        alerter: RideAlerter = this@PlannedLengthRideTest.alerter,
        clock: MonotonicClock = TestClock(testScheduler),
    ): Pair<RideHub, RideInProgress> {
        val rideHub = RideHub(
            { SimulatedTelemetrySource(script, clock) }, clock, TestWallClock(testScheduler), database.rides(),
            backgroundScope, alerter, steadyWatts = { 125 },
        )
        runCurrent()
        rideHub.startRide(plan, backgroundScope)
        runCurrent()
        return rideHub to assertIs<RideHubState.Riding>(rideHub.state.value).ride
    }

    private fun TestScope.pass(time: Duration) {
        advanceTimeBy(time)
        runCurrent()
    }

    private suspend fun assertEndedAt(rideHub: RideHub, rideId: Long, seconds: Int): RideHubState.Ended {
        val ended = assertIs<RideHubState.Ended>(rideHub.state.value)
        assertEquals(rideId, ended.rideId)
        assertEquals(seconds, ended.summary.secondsRidden)
        assertEquals((0 until seconds).toList(), database.rides().samples(rideId).map { it.secondOffset })
        val saved = database.rides().ride(rideId)!!
        assertEquals(RideStatus.Complete, saved.status)
        assertEquals(ended.summary, saved.summary)
        assertEquals(emptyList(), database.rides().pauses(rideId).filter { it.endedAt == null }, "a Pause is left open")
        return ended
    }

    @Test
    fun `a Workout left alone ends itself at its Planned Length and shows its summary`() = runTest(dispatcher) {
        val (rideHub, ride) = start()

        pass(30.minutes - 1.seconds)
        assertIs<RideHubState.Riding>(rideHub.state.value)

        pass(1.seconds)
        assertEndedAt(rideHub, ride.rideId, 1800)
        assertEquals(1, alerter.finishes)

        // Nothing is written afterwards, and nothing more alerts.
        pass(5.minutes)
        assertEquals(1800, database.rides().sampleCount(ride.rideId))
        assertEquals(1, alerter.finishes)
        assertEquals(emptyList(), alerter.signalLosses)
    }

    @Test
    fun `a Pause doesn't use up the Planned Length`() = runTest(dispatcher) {
        val (rideHub, ride) = start()
        pass(10.minutes)
        rideHub.pause()
        pass(5.minutes)
        rideHub.resume()
        pass(19.minutes)
        assertIs<RideHubState.Riding>(rideHub.state.value)

        pass(1.minutes)

        assertEndedAt(rideHub, ride.rideId, 1800)
    }

    @Test
    fun `a Free Ride has no Planned Length and carries on`() = runTest(dispatcher) {
        val (rideHub, ride) = start(RidePlan.FreeRide)

        pass(61.minutes)

        assertIs<RideHubState.Riding>(rideHub.state.value)
        assertEquals(3660, database.rides().sampleCount(ride.rideId))
        assertEquals(0, alerter.finishes)
    }

    @Test
    fun `ending a Workout early by hand gives no finish alert`() = runTest(dispatcher) {
        val (rideHub, ride) = start()
        pass(12.minutes)

        rideHub.endRide()
        runCurrent()

        assertEndedAt(rideHub, ride.rideId, 720)
        assertEquals(0, alerter.finishes)
    }

    @Test
    fun `End ride pressed as the ride finishes leaves one complete ride`() = runTest(dispatcher) {
        val (rideHub, ride) = start()
        // Stops short of running what is due at 30:00, so the last Sample and End ride land together.
        advanceTimeBy(30.minutes)

        rideHub.endRide()
        runCurrent()

        val ended = assertIs<RideHubState.Ended>(rideHub.state.value)
        assertEndedAt(rideHub, ride.rideId, ended.summary.secondsRidden)
        assertEquals(1800, ended.summary.secondsRidden)
        assertEquals(listOf(ride.rideId), database.rides().ridesWithStatus(RideStatus.Complete).map { it.id })
        assertEquals(emptyList(), database.rides().ridesWithStatus(RideStatus.Incomplete))
    }

    @Test
    fun `Pause pressed as the ride finishes leaves no Pause open`() = runTest(dispatcher) {
        // Time can pass the Planned Length before the recording wakes to write its last second.
        var ahead = Duration.ZERO
        val testClock = TestClock(testScheduler)
        val (rideHub, ride) = start(clock = { testClock.now() + ahead })
        pass(30.minutes - 500.milliseconds)
        ahead = 500.milliseconds

        rideHub.pause()
        pass(1.seconds)

        assertEndedAt(rideHub, ride.rideId, 1800)
        assertEquals(1, alerter.finishes)
    }

    @Test
    fun `the bike lost in the final seconds doesn't stop the ride finishing`() = runTest(dispatcher) {
        val (rideHub, ride) = start(
            script = simulatedRide { segment(30.minutes - 6.seconds, watts = 130, cadenceRpm = 85.0, resistance = 30) },
        )

        pass(30.minutes)

        assertEndedAt(rideHub, ride.rideId, 1800)
        assertNull(database.rides().samples(ride.rideId).last().watts)
        assertEquals(1, alerter.finishes)
    }

    @Test
    fun `a failing finish alert doesn't stop the ride being saved`() = runTest(dispatcher) {
        val failing = RecordingAlerter(failing = true)
        val (rideHub, ride) = start(alerter = failing)

        pass(30.minutes)

        assertEndedAt(rideHub, ride.rideId, 1800)
        assertEquals(1, failing.finishes)
    }
}
