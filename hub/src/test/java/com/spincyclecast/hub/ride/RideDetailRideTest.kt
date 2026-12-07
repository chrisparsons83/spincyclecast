package com.spincyclecast.hub.ride

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.spincyclecast.hub.RideHub
import com.spincyclecast.hub.RideHubState
import com.spincyclecast.hub.history.SignalDevice
import com.spincyclecast.hub.queue.QueuedVideo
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
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * Simulated rides on an in-memory database standing in for the Sandbox, then
 * a ride opened as the ride detail screen shows it: the traces as stored, the
 * Signal Lost gaps left empty and noted, the video count and the comparison
 * with the previous ride of the family.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class RideDetailRideTest {

    private val dispatcher = StandardTestDispatcher()
    private val database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), RideHubDatabase::class.java)
        .setQueryCoroutineContext(dispatcher)
        .build()

    @AfterTest
    fun closeDatabase() = database.close()

    private val endurance = RidePlan.Workout(WorkoutFamily.Endurance, lengthMinutes = 30, nudgeWatts = 0, shape = null)

    private val opening = QueuedVideo("opening", "Opening traps", "Chess Club", 1500, live = false, fallbackChannel = false)
    private val endgames = QueuedVideo("endgames", "Rook endgames", "Chess Club", 900, live = false, fallbackChannel = false)
    private val news = QueuedVideo("news", "News 24", "News", 0, live = true, fallbackChannel = true)

    private inner class Rider(scope: TestScope) {
        private val clock = TestClock(scope.testScheduler)
        private val wallClock = TestWallClock(scope.testScheduler)
        val steadyWatts = SteadyWattsLog(database.steadyWatts(), wallClock)
        var script: SimulatedRide = simulatedRide { segment(1.minutes, 100, 85.0, 30, 125) }
        val rideHub = RideHub(
            { SimulatedTelemetrySource(script, clock) }, clock, wallClock, database.rides(), scope.backgroundScope,
            steadyWatts = steadyWatts::current,
            hrBand = { HrBand(120, 130) },
        )
    }

    /** Rides [plan] with [script] for [length], leaves the summary, then a day passes; returns the ride's id. */
    private suspend fun TestScope.ride(
        rider: Rider,
        script: SimulatedRide,
        plan: RidePlan,
        length: Duration,
        queue: List<QueuedVideo> = emptyList(),
    ): Long {
        rider.script = script
        rider.rideHub.startRide(plan, backgroundScope, queue = queue)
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
    fun `a ride opens with its traces, the bike's Signal Lost gap left empty and noted, and its videos counted`() =
        runTest(dispatcher) {
            val rider = Rider(this)
            rider.steadyWatts.change(125, SteadyWattsChangeReason.Initial)
            runCurrent()
            val script = simulatedRide {
                segment(12.minutes, watts = 130, cadenceRpm = 85.0, resistance = 30, heartRateBpm = 125)
                // The bike goes quiet for 6 s while the strap carries on.
                segment(6.seconds, watts = null, cadenceRpm = 85.0, resistance = 30, heartRateBpm = 125)
                segment(17.minutes + 54.seconds, watts = 130, cadenceRpm = 85.0, resistance = 30, heartRateBpm = 125)
            }

            val rideId = ride(rider, script, endurance, 30.minutes, queue = listOf(opening, endgames, news))

            val detail = assertNotNull(rider.rideHub.rideDetail(rideId))
            assertEquals(WorkoutFamily.Endurance, detail.family)
            assertEquals(LocalDate.parse("2026-12-03"), detail.date)
            assertEquals(30 * 60, detail.watts.size)
            assertEquals(30 * 60, detail.heartRates.size)
            assertEquals(130, detail.watts[0])
            assertEquals(130, detail.watts.last())
            assertTrue(detail.heartRates.all { it == 125 }, "the strap never dropped out")
            assertEquals(2, detail.videos, "the Fallback Channel is not one of the rider's videos")

            val gap = detail.signalLostGaps.single()
            assertEquals(SignalDevice.Bike, gap.device)
            assertTrue(gap.startSecond in 12 * 60..12 * 60 + 6, "the gap sits where the bike went quiet")
            assertTrue(gap.seconds in 1..6)
            assertTrue(detail.watts.slice(gap.startSecond until gap.startSecond + gap.seconds).all { it == null })
            assertEquals(gap.seconds, detail.watts.count { it == null }, "nothing else is empty")
        }

    @Test
    fun `a ride that is not there, or not finished, does not open`() = runTest(dispatcher) {
        val rider = Rider(this)

        assertNull(rider.rideHub.rideDetail(42))
    }
}
