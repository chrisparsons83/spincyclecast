package com.spincyclecast.hub

import com.spincyclecast.hub.telemetry.ConnectionState
import com.spincyclecast.hub.telemetry.SimulatedTelemetrySource
import com.spincyclecast.hub.telemetry.TestClock
import com.spincyclecast.hub.telemetry.simulatedRide
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class RideHubViewModelTest {

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `the Ride Hub view model exposes the live numbers of a simulated ride`() {
        val dispatcher = StandardTestDispatcher()
        Dispatchers.setMain(dispatcher)
        runTest(dispatcher) {
            val ride = simulatedRide {
                segment(1.minutes, watts = 100, cadenceRpm = 80.0, resistance = 20, heartRateBpm = 110)
                segment(1.minutes, watts = 175, cadenceRpm = 90.0, resistance = 35, heartRateBpm = 131)
            }
            val rideHub = RideHubViewModel(SimulatedTelemetrySource(ride, TestClock(testScheduler)))

            advanceTimeBy(75.seconds)
            runCurrent()

            assertEquals(
                LiveNumbers(
                    watts = 175, cadenceRpm = 90.0, resistance = 35, heartRateBpm = 131,
                    bike = ConnectionState.Connected, hrStrap = ConnectionState.Connected,
                ),
                rideHub.numbers.value,
            )
        }
    }
}
