package com.spincyclecast.hub.ride

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.spincyclecast.hub.RideHub
import com.spincyclecast.hub.RideHubState
import com.spincyclecast.hub.history.FitnessPoint
import com.spincyclecast.hub.history.SteadyWattsStep
import com.spincyclecast.hub.settings.HrBand
import com.spincyclecast.hub.storage.RideHubDatabase
import com.spincyclecast.hub.storage.SteadyWattsChangeReason
import com.spincyclecast.hub.storage.WorkoutFamily
import com.spincyclecast.hub.telemetry.SimulatedRide
import com.spincyclecast.hub.telemetry.SimulatedTelemetrySource
import com.spincyclecast.hub.telemetry.TestClock
import com.spincyclecast.hub.telemetry.TestWallClock
import com.spincyclecast.hub.telemetry.simulatedRide
import com.spincyclecast.hub.workout.SteadyWattsLog
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes

/**
 * Simulated rides on an in-memory database standing in for the Sandbox, then
 * History as the rider opens it: worked out from the stored rides and the
 * Steady Watts log alone.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class HistoryRideTest {

    private val dispatcher = StandardTestDispatcher()
    private val database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), RideHubDatabase::class.java)
        .setQueryCoroutineContext(dispatcher)
        .build()

    @AfterTest
    fun closeDatabase() = database.close()

    private val endurance = RidePlan.Workout(WorkoutFamily.Endurance, lengthMinutes = 30, nudgeWatts = 0, shape = null)

    private fun steady(length: Duration, watts: Int) = simulatedRide {
        segment(length, watts = watts, cadenceRpm = 85.0, resistance = 30, heartRateBpm = 125)
    }

    private inner class Rider(scope: TestScope) {
        var script: SimulatedRide = steady(1.minutes, 100)
        private val clock = TestClock(scope.testScheduler)
        val wallClock = TestWallClock(scope.testScheduler)
        val steadyWatts = SteadyWattsLog(database.steadyWatts(), wallClock)
        val rideHub = RideHub(
            { SimulatedTelemetrySource(script, clock) }, clock, wallClock, database.rides(), scope.backgroundScope,
            steadyWatts = steadyWatts::current,
            changeSteadyWatts = steadyWatts::change,
            hrBand = { HrBand(120, 130) },
            steadyWattsChanges = { steadyWatts.changes.first() },
        )
    }

    /** Rides [plan] with [script] for [length], leaves the summary, then a day passes; returns the ride's id. */
    private suspend fun TestScope.ride(rider: Rider, script: SimulatedRide, plan: RidePlan, length: Duration): Long {
        rider.script = script
        rider.rideHub.startRide(plan, backgroundScope)
        advanceTimeBy(length)
        runCurrent()
        rider.rideHub.endRide()
        runCurrent()
        val ended = assertIs<RideHubState.Ended>(rider.rideHub.state.value)
        rider.rideHub.done()
        advanceTimeBy(1.days)
        runCurrent()
        return ended.rideId
    }

    @Test
    fun `History shows the rides just ridden, Free Rides included, and opens any of them`() = runTest(dispatcher) {
        val rider = Rider(this)
        rider.steadyWatts.change(125, SteadyWattsChangeReason.Initial)
        runCurrent()

        // Thursday 3 and Friday 4 December 2026.
        val enduranceId = ride(rider, steady(30.minutes, 130), endurance, 30.minutes)
        val freeRideId = ride(rider, steady(20.minutes, 150), RidePlan.FreeRide, 20.minutes)

        val history = rider.rideHub.history()

        val thursday = LocalDate.parse("2026-12-03")
        assertEquals(2, history.ridesPerWeek.last().rides)
        assertEquals(listOf(freeRideId, enduranceId), history.rides.map { it.rideId })
        assertEquals(listOf(listOf(enduranceId), listOf(freeRideId)), history.thisWeek.days.drop(3).take(2).map { day -> day.rides.map { it.rideId } })
        // 234 kJ and 180 kJ, at kcal = kJ / (0.24 × 4.184).
        assertEquals(412, history.thisWeek.kilocalories)
        assertEquals(50, history.thisWeek.minutes)
        assertEquals(412, history.calories.monthKilocalories)
        assertEquals(listOf(FitnessPoint(thursday, 130.0)), history.fitness.wattsAtTargetHr)
        assertEquals(listOf(SteadyWattsStep(thursday, 125, accepted = false)), history.fitness.steadyWatts)

        val opened = assertNotNull(rider.rideHub.savedRide(enduranceId))
        assertEquals(WorkoutFamily.Endurance, opened.workoutFamily)
        assertEquals(30 * 60, opened.summary.secondsRidden)
        assertEquals(false, opened.offersDiscard)
        assertIs<RideHubState.Start>(rider.rideHub.state.value, "opening a ride from History leaves the Ride Hub at the start")

        rider.rideHub.deleteSavedRide(freeRideId)

        assertNull(rider.rideHub.savedRide(freeRideId))
        assertEquals(listOf(enduranceId), rider.rideHub.history().rides.map { it.rideId })
    }
}
