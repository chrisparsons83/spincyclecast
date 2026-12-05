package com.spincyclecast.hub.ride

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.spincyclecast.hub.RideHub
import com.spincyclecast.hub.RideHubState
import com.spincyclecast.hub.queue.QueuedVideo
import com.spincyclecast.hub.storage.RideHubDatabase
import com.spincyclecast.hub.storage.SteadyWattsChangeReason
import com.spincyclecast.hub.storage.WorkoutFamily
import com.spincyclecast.hub.storage.queuedVideos
import com.spincyclecast.hub.telemetry.SimulatedTelemetrySource
import com.spincyclecast.hub.telemetry.TestClock
import com.spincyclecast.hub.telemetry.TestWallClock
import com.spincyclecast.hub.telemetry.simulatedRide
import com.spincyclecast.hub.workout.SteadyWattsLog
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
import kotlin.time.Duration.Companion.minutes

/** Each ride keeps the Ride Queue it started with. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class RideQueueRideTest {

    private val dispatcher = StandardTestDispatcher()
    private val database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), RideHubDatabase::class.java)
        .setQueryCoroutineContext(dispatcher)
        .build()

    @AfterTest
    fun closeDatabase() = database.close()

    private val opening = QueuedVideo("opening", "Opening traps", "Chess Club", 1500, live = false, fallbackChannel = false)
    private val race = QueuedVideo("race", "Sprint, live", "Biathlon World", 0, live = true, fallbackChannel = false)
    private val news = QueuedVideo("news", "News 24", "News", 0, live = true, fallbackChannel = true)

    @Test
    fun `each ride stores its own Ride Queue in order, and deleting the ride deletes it`() = runTest(dispatcher) {
        val wallClock = TestWallClock(testScheduler)
        val steadyWatts = SteadyWattsLog(database.steadyWatts(), wallClock)
        steadyWatts.change(200, SteadyWattsChangeReason.Initial)
        val clock = TestClock(testScheduler)
        val script = simulatedRide { segment(40.minutes, watts = 180, cadenceRpm = 85.0, resistance = 30) }
        val rides = database.rides()
        val rideHub = RideHub(
            { SimulatedTelemetrySource(script, clock) }, clock, wallClock, rides, backgroundScope,
            steadyWatts = steadyWatts::current,
        )

        rideHub.startRide(
            RidePlan.Workout(WorkoutFamily.Endurance, lengthMinutes = 30, nudgeWatts = 0, shape = null),
            backgroundScope,
            queue = listOf(opening, race, news),
        )
        val workout = assertIs<RideHubState.Riding>(rideHub.state.value).ride.rideId
        advanceTimeBy(1.minutes)
        rideHub.endRide()
        runCurrent()
        rideHub.done()

        rideHub.startRide(RidePlan.FreeRide, backgroundScope)
        val freeRide = assertIs<RideHubState.Riding>(rideHub.state.value).ride.rideId
        advanceTimeBy(1.minutes)
        rideHub.endRide()
        runCurrent()

        assertEquals(listOf(opening, race, news), rides.queuedVideos(workout))
        assertEquals(emptyList(), rides.queuedVideos(freeRide))

        rideHub.deleteRide(workout)
        runCurrent()
        assertEquals(emptyList(), rides.queuedVideos(workout))
    }
}
