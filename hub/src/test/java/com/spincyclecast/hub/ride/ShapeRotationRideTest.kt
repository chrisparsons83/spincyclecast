package com.spincyclecast.hub.ride

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.spincyclecast.hub.RideHub
import com.spincyclecast.hub.RideHubState
import com.spincyclecast.hub.storage.RideHubDatabase
import com.spincyclecast.hub.storage.WorkoutFamily
import com.spincyclecast.hub.storage.workoutSteps
import com.spincyclecast.hub.telemetry.SimulatedTelemetrySource
import com.spincyclecast.hub.telemetry.TestClock
import com.spincyclecast.hub.telemetry.TestWallClock
import com.spincyclecast.hub.telemetry.simulatedRide
import com.spincyclecast.hub.workout.WorkoutShape
import com.spincyclecast.hub.workout.generateWorkout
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
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

/** Shape rotation worked out from the Workouts actually ridden and saved. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ShapeRotationRideTest {

    private val dispatcher = StandardTestDispatcher()
    private val database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), RideHubDatabase::class.java)
        .setQueryCoroutineContext(dispatcher)
        .build()

    @AfterTest
    fun closeDatabase() = database.close()

    @Test
    fun `a Workout is saved with the shape ridden and its steps`() = runTest(dispatcher) {
        val rideHub = rideHub()

        val rideId = ride(rideHub, WorkoutFamily.Hills, WorkoutShape.SteadyClimbs, 45.minutes)

        val ride = database.rides().ride(rideId)!!
        assertEquals(WorkoutFamily.Hills, ride.workoutFamily)
        assertEquals(WorkoutShape.SteadyClimbs, ride.workoutShape)
        assertEquals(
            generateWorkout(WorkoutFamily.Hills, WorkoutShape.SteadyClimbs, 45, steadyWatts = 160, nudgeWatts = 0),
            database.rides().workoutSteps(rideId),
        )
    }

    @Test
    fun `the rotation follows the shape actually ridden, swaps and early ends included, family by family`() = runTest(dispatcher) {
        val rideHub = rideHub()
        assertEquals(WorkoutShape.ShortIntervals, rideHub.shapeRotation().next(WorkoutFamily.Intervals, 45))

        // The rider swaps the suggested Short Intervals for Long Intervals and ends after 10 minutes.
        ride(rideHub, WorkoutFamily.Intervals, WorkoutShape.LongIntervals, 10.minutes)
        ride(rideHub, WorkoutFamily.Hills, WorkoutShape.ShortClimbs, 45.minutes)

        val rotation = rideHub.shapeRotation()
        assertEquals(WorkoutShape.ShortIntervals, rotation.next(WorkoutFamily.Intervals, 45), "after Long Intervals, round to the first")
        assertEquals(WorkoutShape.SteadyClimbs, rotation.next(WorkoutFamily.Hills, 45))
        assertEquals(WorkoutShape.QuickSwings, rotation.next(WorkoutFamily.Variance, 45), "Variance not ridden yet")
    }

    @Test
    fun `a discarded false start never moves the rotation`() = runTest(dispatcher) {
        val rideHub = rideHub()
        ride(rideHub, WorkoutFamily.Variance, WorkoutShape.QuickSwings, 45.minutes)

        rideHub.startRide(RidePlan.Workout(WorkoutFamily.Variance, 45, nudgeWatts = 0, shape = WorkoutShape.LongSwings), backgroundScope)
        advanceTimeBy(2.minutes)
        rideHub.endRide()
        runCurrent()
        val ended = assertIs<RideHubState.Ended>(rideHub.state.value)
        assertEquals(true, ended.offersDiscard)
        rideHub.deleteRide(ended.rideId)
        runCurrent()

        assertEquals(WorkoutShape.LongSwings, rideHub.shapeRotation().next(WorkoutFamily.Variance, 45))
    }

    private fun TestScope.rideHub(): RideHub {
        val clock = TestClock(testScheduler)
        val script = simulatedRide { segment(60.minutes, watts = 160, cadenceRpm = 88.0, resistance = 30) }
        return RideHub(
            { SimulatedTelemetrySource(script, clock) }, clock, TestWallClock(testScheduler), database.rides(), backgroundScope,
            steadyWatts = { 160 },
        )
    }

    /** Rides a 45-minute Workout of [shape] for [riddenFor], ends and keeps it; returns its id. */
    private suspend fun TestScope.ride(rideHub: RideHub, family: WorkoutFamily, shape: WorkoutShape, riddenFor: Duration): Long {
        rideHub.startRide(RidePlan.Workout(family, 45, nudgeWatts = 0, shape = shape), backgroundScope)
        advanceTimeBy(riddenFor)
        rideHub.endRide()
        runCurrent()
        val ended = assertIs<RideHubState.Ended>(rideHub.state.value)
        rideHub.done()
        return ended.rideId
    }
}
