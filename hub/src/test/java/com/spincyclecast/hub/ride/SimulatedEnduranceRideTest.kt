package com.spincyclecast.hub.ride

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.spincyclecast.hub.RideHub
import com.spincyclecast.hub.RideHubState
import com.spincyclecast.hub.settings.HrBand
import com.spincyclecast.hub.storage.RideHubDatabase
import com.spincyclecast.hub.storage.RideMode
import com.spincyclecast.hub.storage.RideStatus
import com.spincyclecast.hub.storage.SteadyWattsChangeReason
import com.spincyclecast.hub.storage.WorkoutFamily
import com.spincyclecast.hub.storage.workoutSteps
import com.spincyclecast.hub.telemetry.SimulatedTelemetrySource
import com.spincyclecast.hub.telemetry.TestClock
import com.spincyclecast.hub.telemetry.TestWallClock
import com.spincyclecast.hub.telemetry.simulatedRide
import com.spincyclecast.hub.workout.CadenceBand
import com.spincyclecast.hub.workout.SteadyWattsLog
import com.spincyclecast.hub.workout.StepKind
import com.spincyclecast.hub.workout.WattBand
import com.spincyclecast.hub.workout.WorkoutStep
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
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
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** A whole Endurance Workout, driven by a simulated Telemetry Source from start to summary. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class SimulatedEnduranceRideTest {

    private val dispatcher = StandardTestDispatcher()
    private val database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), RideHubDatabase::class.java)
        .setQueryCoroutineContext(dispatcher)
        .build()

    @AfterTest
    fun closeDatabase() = database.close()

    @Test
    fun `a nudged 30-minute Endurance ride runs its steps, is saved with its plan and summarises time in band per step`() = runTest(dispatcher) {
        val wallClock = TestWallClock(testScheduler)
        val steadyWatts = SteadyWattsLog(database.steadyWatts(), wallClock)
        steadyWatts.change(200, SteadyWattsChangeReason.Initial)
        // The rider follows the targets of 200 W nudged down 20 W, except a
        // minute too hard at the end of the block.
        val script = simulatedRide {
            segment(2.minutes, watts = 117, cadenceRpm = 65.0, resistance = 20, heartRateBpm = 110)
            segment(22.minutes, watts = 180, cadenceRpm = 88.0, resistance = 30, heartRateBpm = 124)
            segment(1.minutes, watts = 200, cadenceRpm = 92.0, resistance = 32, heartRateBpm = 130)
            segment(3.minutes, watts = 180, cadenceRpm = 88.0, resistance = 30, heartRateBpm = 124)
            segment(2.minutes, watts = 117, cadenceRpm = 65.0, resistance = 20, heartRateBpm = 112)
        }
        val clock = TestClock(testScheduler)
        val rideHub = RideHub(
            { SimulatedTelemetrySource(script, clock) }, clock, wallClock, database.rides(), backgroundScope,
            steadyWatts = steadyWatts::current,
            hrBand = { HrBand(118, 128) },
        )

        rideHub.startRide(RidePlan.Workout(WorkoutFamily.Endurance, lengthMinutes = 30, nudgeWatts = -20, shape = null), backgroundScope)
        val riding = assertIs<RideHubState.Riding>(rideHub.state.value)
        assertEquals(1800, riding.ride.plannedLengthSeconds, "the Ride Screen knows how long the ride is")

        advanceTimeBy(61.seconds)
        runCurrent()
        assertEquals(
            StepReadout(StepKind.WarmUp, WattBand(108, 126), secondsLeft = 59),
            riding.ride.cue.value?.readout,
        )

        advanceTimeBy(28.minutes - 61.seconds)
        runCurrent()
        assertEquals(
            StepReadout(StepKind.CoolDown, WattBand(108, 126), secondsLeft = 120),
            riding.ride.cue.value?.readout,
        )

        advanceTimeBy(2.minutes)
        runCurrent()
        assertNull(
            riding.ride.cue.value?.readout,
            "the Workout is over; the rider rides on or ends",
        )

        rideHub.endRide()
        runCurrent()
        val ended = assertIs<RideHubState.Ended>(rideHub.state.value)

        val spin = CadenceBand(60, 70)
        val steps = listOf(
            WorkoutStep(0, 120, StepKind.WarmUp, WattBand(108, 126), spin),
            WorkoutStep(120, 1680, StepKind.EnduranceBlock, WattBand(171, 189), CadenceBand(80, 95)),
            WorkoutStep(1680, 1800, StepKind.CoolDown, WattBand(108, 126), spin),
        )
        assertEquals(steps, ended.steps)
        assertEquals(steps, database.rides().workoutSteps(ended.rideId), "the steps are frozen on the ride")
        // Each change of target takes a couple of seconds of smoothing to come
        // into band, and the block loses all but the first second of the hard minute.
        assertEquals(listOf(120, 1498, 118), ended.summary.stepSecondsInBand)

        val ride = database.rides().ride(ended.rideId)!!
        assertEquals(RideMode.Workout, ride.mode)
        assertEquals(WorkoutFamily.Endurance, ride.workoutFamily)
        assertEquals(1800, ride.plannedLengthSeconds)
        assertEquals(200, ride.steadyWatts)
        assertEquals(-20, ride.nudgeWatts)
        assertEquals(118, ride.hrBandLowBpm)
        assertEquals(128, ride.hrBandHighBpm)
        assertEquals(RideStatus.Complete, ride.status)
        assertEquals(ended.summary, ride.summary)
        assertEquals(200, steadyWatts.current(), "a nudge never moves Steady Watts")
    }

    @Test
    fun `a Workout cannot start before Steady Watts is set`() = runTest(dispatcher) {
        val clock = TestClock(testScheduler)
        val script = simulatedRide { segment(1.minutes, watts = 150, cadenceRpm = 85.0, resistance = 30) }
        val rideHub = RideHub(
            { SimulatedTelemetrySource(script, clock) }, clock, TestWallClock(testScheduler), database.rides(), backgroundScope,
            steadyWatts = { null },
        )

        rideHub.startRide(RidePlan.Workout(WorkoutFamily.Endurance, lengthMinutes = 30, nudgeWatts = 0, shape = null), backgroundScope)

        assertEquals(RideHubState.Start, rideHub.state.value)
        assertEquals(emptyList(), database.rides().allRides())
    }
}
