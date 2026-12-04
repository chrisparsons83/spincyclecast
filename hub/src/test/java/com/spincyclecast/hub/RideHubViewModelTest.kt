package com.spincyclecast.hub

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.spincyclecast.hub.storage.RideHubDatabase
import com.spincyclecast.hub.telemetry.SimulatedTelemetrySource
import com.spincyclecast.hub.telemetry.TestClock
import com.spincyclecast.hub.telemetry.simulatedRide
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
            val viewModel = RideHubViewModel(rideHub) { backgroundScope.launch { rideHub.startFreeRide(backgroundScope) } }
            assertEquals(RideHubState.Start, viewModel.state.value)

            viewModel.startFreeRide()
            runCurrent()
            val riding = assertIs<RideHubState.Riding>(viewModel.state.value)
            advanceTimeBy(5.minutes)
            runCurrent()
            assertEquals(300, riding.session.recorder.secondsRidden.value)

            viewModel.endRide()
            runCurrent()
            val ended = assertIs<RideHubState.Ended>(viewModel.state.value)
            assertEquals(300, ended.summary.secondsRidden)
            assertEquals(45.0, ended.summary.kilojoules, 1e-9)

            viewModel.done()
            assertEquals(RideHubState.Start, viewModel.state.value)
        }
    }
}
