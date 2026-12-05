package com.spincyclecast.hub

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.spincyclecast.hub.queue.QueueBuilder
import com.spincyclecast.hub.ride.RidePlan
import com.spincyclecast.hub.storage.RideHubDatabase
import com.spincyclecast.hub.storage.WorkoutFamily
import com.spincyclecast.hub.storage.queuedVideos
import com.spincyclecast.hub.telemetry.SimulatedTelemetrySource
import com.spincyclecast.hub.telemetry.TestClock
import com.spincyclecast.hub.telemetry.TestWallClock
import com.spincyclecast.hub.telemetry.simulatedRide
import com.spincyclecast.hub.workout.WorkoutShape
import com.spincyclecast.hub.youtube.FakeYouTubeGateway
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Clock
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.minutes

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class RideHubViewModelTest {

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
    fun `a Free Ride goes from the start to the Ride Screen to its summary, and Done returns to the start`() {
        Dispatchers.setMain(dispatcher)
        runTest(dispatcher) {
            val clock = TestClock(testScheduler)
            val script = simulatedRide { segment(10.minutes, watts = 150, cadenceRpm = 85.0, resistance = 30) }
            val rideHub = RideHub({ SimulatedTelemetrySource(script, clock) }, clock, Clock.systemUTC(), database.rides(), backgroundScope)
            // The ride service starts the ride in its own scope.
            val viewModel = RideHubViewModel(
                MutableStateFlow(rideHub),
                startRideService = { plan, queue -> backgroundScope.launch { rideHub.startRide(plan, backgroundScope, queue) } },
                resumeRideService = {},
            )
            assertEquals(RideHubState.Start, viewModel.state.value)

            viewModel.startRide(RidePlan.FreeRide)
            runCurrent()
            val riding = assertIs<RideHubState.Riding>(viewModel.state.value)
            advanceTimeBy(5.minutes)
            runCurrent()
            assertEquals(300, riding.ride.recorder.secondsRidden.value)

            viewModel.endRide()
            runCurrent()
            val ended = assertIs<RideHubState.Ended>(viewModel.state.value)
            assertEquals(300, ended.summary.secondsRidden)
            assertEquals(45.0, ended.summary.kilojoules, 1e-9)

            viewModel.done()
            runCurrent()
            assertEquals(RideHubState.Start, viewModel.state.value)
        }
    }

    @Test
    fun `a ride under five minutes ridden is offered for discard however long it was paused, and discarding deletes it with its Samples and pauses`() {
        Dispatchers.setMain(dispatcher)
        runTest(dispatcher) {
            val clock = TestClock(testScheduler)
            val script = simulatedRide { segment(10.minutes, watts = 150, cadenceRpm = 85.0, resistance = 30) }
            val rideHub = RideHub(
                { SimulatedTelemetrySource(script, clock) }, clock, TestWallClock(testScheduler), database.rides(), backgroundScope,
            )
            val viewModel = RideHubViewModel(
                MutableStateFlow(rideHub),
                startRideService = { plan, queue -> backgroundScope.launch { rideHub.startRide(plan, backgroundScope, queue) } },
                resumeRideService = {},
            )

            viewModel.startRide(RidePlan.FreeRide)
            runCurrent()
            val riding = assertIs<RideHubState.Riding>(viewModel.state.value)
            val rideId = riding.ride.rideId

            advanceTimeBy(2.minutes)
            runCurrent()
            viewModel.pause()
            runCurrent()
            assertEquals(true, riding.ride.recorder.paused.value)
            advanceTimeBy(4.minutes)
            runCurrent()
            viewModel.resume()
            runCurrent()
            assertEquals(false, riding.ride.recorder.paused.value)
            advanceTimeBy(1.minutes)
            runCurrent()

            viewModel.endRide()
            runCurrent()
            val ended = assertIs<RideHubState.Ended>(viewModel.state.value)
            assertEquals(180, ended.summary.secondsRidden)
            assertEquals(true, ended.offersDiscard)

            viewModel.deleteRide(ended.rideId)
            runCurrent()

            assertEquals(RideHubState.Start, viewModel.state.value)
            assertNull(database.rides().ride(rideId))
            assertEquals(emptyList(), database.rides().samples(rideId))
            assertEquals(emptyList(), database.rides().pauses(rideId))
        }
    }

    @Test
    fun `a ride of five minutes or more is not offered for discard, and any ride can be deleted with its Samples`() {
        Dispatchers.setMain(dispatcher)
        runTest(dispatcher) {
            val clock = TestClock(testScheduler)
            val script = simulatedRide { segment(10.minutes, watts = 150, cadenceRpm = 85.0, resistance = 30) }
            val rideHub = RideHub(
                { SimulatedTelemetrySource(script, clock) }, clock, TestWallClock(testScheduler), database.rides(), backgroundScope,
            )
            val viewModel = RideHubViewModel(
                MutableStateFlow(rideHub),
                startRideService = { plan, queue -> backgroundScope.launch { rideHub.startRide(plan, backgroundScope, queue) } },
                resumeRideService = {},
            )

            viewModel.startRide(RidePlan.FreeRide)
            runCurrent()
            advanceTimeBy(5.minutes)
            runCurrent()
            viewModel.endRide()
            runCurrent()
            val ended = assertIs<RideHubState.Ended>(viewModel.state.value)
            assertEquals(false, ended.offersDiscard)
            val rideId = ended.rideId

            viewModel.deleteRide(rideId)
            runCurrent()

            assertEquals(RideHubState.Start, viewModel.state.value)
            assertNull(database.rides().ride(rideId))
            assertEquals(emptyList(), database.rides().samples(rideId))
        }
    }

    @Test
    fun `the wizard's shape rotation is worked out from history again each time the Ride Hub is back at the start`() {
        Dispatchers.setMain(dispatcher)
        runTest(dispatcher) {
            val clock = TestClock(testScheduler)
            val script = simulatedRide { segment(60.minutes, watts = 150, cadenceRpm = 85.0, resistance = 30) }
            val rideHub = RideHub(
                { SimulatedTelemetrySource(script, clock) }, clock, TestWallClock(testScheduler), database.rides(), backgroundScope,
                steadyWatts = { 150 },
            )
            val viewModel = RideHubViewModel(
                MutableStateFlow(rideHub),
                startRideService = { plan, queue -> backgroundScope.launch { rideHub.startRide(plan, backgroundScope, queue) } },
                resumeRideService = {},
            )
            runCurrent()
            assertEquals(WorkoutShape.ShortIntervals, viewModel.shapeRotation.value?.next(WorkoutFamily.Intervals, 45))

            viewModel.startRide(RidePlan.Workout(WorkoutFamily.Intervals, 45, nudgeWatts = 0, shape = WorkoutShape.ShortIntervals))
            runCurrent()
            advanceTimeBy(45.minutes)
            viewModel.endRide()
            runCurrent()
            viewModel.done()
            runCurrent()

            assertEquals(WorkoutShape.ClassicIntervals, viewModel.shapeRotation.value?.next(WorkoutFamily.Intervals, 45))
        }
    }

    @Test
    fun `the wizard's Weekly Plan is worked out from history again each time the Ride Hub is back at the start`() {
        Dispatchers.setMain(dispatcher)
        runTest(dispatcher) {
            val clock = TestClock(testScheduler)
            val script = simulatedRide { segment(60.minutes, watts = 150, cadenceRpm = 85.0, resistance = 30) }
            val rideHub = RideHub(
                { SimulatedTelemetrySource(script, clock) }, clock, TestWallClock(testScheduler), database.rides(), backgroundScope,
                steadyWatts = { 150 },
            )
            val viewModel = RideHubViewModel(
                MutableStateFlow(rideHub),
                startRideService = { plan, queue -> backgroundScope.launch { rideHub.startRide(plan, backgroundScope, queue) } },
                resumeRideService = {},
            )
            runCurrent()
            assertEquals(WorkoutFamily.Intervals, viewModel.weeklyPlan.value?.suggestedFamily)
            assertEquals(0, viewModel.weeklyPlan.value?.ridesThisWeek?.size)

            viewModel.startRide(RidePlan.Workout(WorkoutFamily.Intervals, 45, nudgeWatts = 0, shape = WorkoutShape.ShortIntervals))
            runCurrent()
            assertNull(viewModel.weeklyPlan.value, "the plan from before the ride is dropped, so the wizard never opens on it")
            advanceTimeBy(60.minutes)
            viewModel.endRide()
            runCurrent()
            assertNull(viewModel.weeklyPlan.value)
            viewModel.done()
            runCurrent()

            assertEquals(1, viewModel.weeklyPlan.value?.ridesThisWeek?.size)
            assertEquals(WorkoutFamily.Endurance, viewModel.weeklyPlan.value?.suggestedFamily)
        }
    }

    @Test
    fun `each ride takes the Ride Queue built for it, so the next ride starts with an empty one, and a ride that never begins leaves it`() {
        Dispatchers.setMain(dispatcher)
        runTest(dispatcher) {
            val clock = TestClock(testScheduler)
            val wallClock = TestWallClock(testScheduler)
            val script = simulatedRide { segment(10.minutes, watts = 150, cadenceRpm = 85.0, resistance = 30) }
            val rideHub = RideHub({ SimulatedTelemetrySource(script, clock) }, clock, wallClock, database.rides(), backgroundScope)
            val gateway = FakeYouTubeGateway()
            val chess = gateway.addChannel("chess", "Chess Club")
            gateway.upload(chess, "endgames", wallClock.instant(), durationSeconds = 600, title = "Rook endgames")
            val builder = QueueBuilder(gateway, wallClock, region = null, scope = backgroundScope)
            val viewModel = RideHubViewModel(
                MutableStateFlow(rideHub),
                startRideService = { plan, queue -> backgroundScope.launch { rideHub.startRide(plan, backgroundScope, queue) } },
                resumeRideService = {},
                queue = { builder.queue.value },
                clearQueue = builder::clear,
            )
            builder.refreshFeed()
            runCurrent()
            builder.add(builder.feed.value.videos.single())

            // A ride that never begins (a Workout before any Steady Watts) keeps the queue.
            viewModel.startRide(RidePlan.Workout(WorkoutFamily.Endurance, 30, 0, null))
            runCurrent()
            assertEquals(RideHubState.Start, viewModel.state.value)
            assertEquals(listOf("endgames"), builder.queue.value.map { it.videoId })

            viewModel.startRide(RidePlan.FreeRide)
            runCurrent()
            val first = assertIs<RideHubState.Riding>(viewModel.state.value).ride.rideId
            assertEquals(emptyList(), builder.queue.value)
            viewModel.endRide()
            runCurrent()
            viewModel.done()
            runCurrent()

            viewModel.startRide(RidePlan.FreeRide)
            runCurrent()
            val second = assertIs<RideHubState.Riding>(viewModel.state.value).ride.rideId
            viewModel.endRide()
            runCurrent()

            assertEquals(listOf("endgames"), database.rides().queuedVideos(first).map { it.videoId })
            assertEquals(emptyList(), database.rides().queuedVideos(second))
        }
    }
}
