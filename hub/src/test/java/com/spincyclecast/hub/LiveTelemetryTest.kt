package com.spincyclecast.hub

import com.spincyclecast.hub.telemetry.ConnectionState
import com.spincyclecast.hub.telemetry.SimulatedTelemetrySource
import com.spincyclecast.hub.telemetry.TestClock
import com.spincyclecast.hub.telemetry.simulatedRide
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class LiveTelemetryTest {

    private val warmUpThenWork = simulatedRide {
        segment(1.minutes, watts = 100, cadenceRpm = 80.0, resistance = 20, heartRateBpm = 110)
        segment(2.minutes, watts = 210, cadenceRpm = 92.5, resistance = 41, heartRateBpm = 138)
    }

    @Test
    fun `the Ride Hub shows live watts, cadence, resistance and HR as a simulated ride plays`() = runTest {
        val live = LiveTelemetry(SimulatedTelemetrySource(warmUpThenWork, TestClock(testScheduler)), backgroundScope)

        advanceTimeBy(30.seconds)
        runCurrent()
        assertEquals(
            LiveNumbers(
                watts = 100, cadenceRpm = 80.0, resistance = 20, heartRateBpm = 110,
                bike = ConnectionState.Connected, hrStrap = ConnectionState.Connected,
            ),
            live.numbers.value,
        )

        advanceTimeBy(60.seconds)
        runCurrent()
        assertEquals(
            LiveNumbers(
                watts = 210, cadenceRpm = 92.5, resistance = 41, heartRateBpm = 138,
                bike = ConnectionState.Connected, hrStrap = ConnectionState.Connected,
            ),
            live.numbers.value,
        )
    }

    @Test
    fun `when the simulated ride ends both devices disconnect and their numbers clear`() = runTest {
        val live = LiveTelemetry(SimulatedTelemetrySource(warmUpThenWork, TestClock(testScheduler)), backgroundScope)

        advanceTimeBy(3.minutes + 1.seconds)
        runCurrent()

        assertEquals(LiveNumbers(bike = ConnectionState.Disconnected, hrStrap = ConnectionState.Disconnected), live.numbers.value)
    }

    @Test
    fun `a ride without the HR Strap shows no HR and the strap as disconnected`() = runTest {
        val noStrap = simulatedRide {
            segment(5.minutes, watts = 150, cadenceRpm = 85.0, resistance = 30)
        }
        val live = LiveTelemetry(SimulatedTelemetrySource(noStrap, TestClock(testScheduler)), backgroundScope)

        advanceTimeBy(2.minutes)
        runCurrent()

        assertEquals(
            LiveNumbers(
                watts = 150, cadenceRpm = 85.0, resistance = 30, heartRateBpm = null,
                bike = ConnectionState.Connected, hrStrap = ConnectionState.Disconnected,
            ),
            live.numbers.value,
        )
    }
}
