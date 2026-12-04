package com.spincyclecast.hub.telemetry

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

class SimulatedTelemetrySourceTest {

    @Test
    fun `plays the script with the bike at 2 Hz, the strap at 1 Hz, timestamped on the test clock`() = runTest {
        val ride = simulatedRide {
            segment(1.seconds, watts = 120, cadenceRpm = 84.5, resistance = 25, heartRateBpm = 118)
            segment(1.seconds, watts = 180, cadenceRpm = 90.0, resistance = 35, heartRateBpm = 121)
        }
        delay(10.seconds) // the ride starts at a virtual time other than zero

        val events = SimulatedTelemetrySource(ride, TestClock(testScheduler)).events.toList()

        assertEquals(
            listOf(
                ConnectionChange(10.seconds, TelemetryDevice.Bike, ConnectionState.Connected),
                ConnectionChange(10.seconds, TelemetryDevice.HrStrap, ConnectionState.Connected),
                BikeReading(10.seconds, watts = 120, cadenceRpm = 84.5, resistance = 25),
                HrReading(10.seconds, bpm = 118),
                BikeReading(10_500.milliseconds, watts = 120, cadenceRpm = 84.5, resistance = 25),
                BikeReading(11.seconds, watts = 180, cadenceRpm = 90.0, resistance = 35),
                HrReading(11.seconds, bpm = 121),
                BikeReading(11_500.milliseconds, watts = 180, cadenceRpm = 90.0, resistance = 35),
                ConnectionChange(12.seconds, TelemetryDevice.Bike, ConnectionState.Disconnected),
                ConnectionChange(12.seconds, TelemetryDevice.HrStrap, ConnectionState.Disconnected),
            ),
            events,
        )
    }

    @Test
    fun `segments that are not whole bike intervals keep to the script's timeline`() = runTest {
        val ride = simulatedRide {
            segment(750.milliseconds, watts = 100, cadenceRpm = 80.0, resistance = 20)
            segment(750.milliseconds, watts = 200, cadenceRpm = 90.0, resistance = 40)
            segment(500.milliseconds, watts = 300, cadenceRpm = 95.0, resistance = 60)
        }

        val events = SimulatedTelemetrySource(ride, TestClock(testScheduler)).events.toList()

        assertEquals(
            listOf(0.milliseconds to 100, 500.milliseconds to 100, 1_000.milliseconds to 200, 1_500.milliseconds to 300),
            events.filterIsInstance<BikeReading>().map { it.at to it.watts },
        )
        assertEquals(2.seconds, events.last().at)
    }

    @Test
    fun `a bike that goes Signal Lost sends no bike readings while the strap carries on`() = runTest {
        val ride = simulatedRide {
            segment(1.seconds, watts = 120, cadenceRpm = 84.5, resistance = 25, heartRateBpm = 118)
            segment(2.seconds, watts = null, cadenceRpm = 0.0, resistance = 0, heartRateBpm = 118)
            segment(1.seconds, watts = 180, cadenceRpm = 90.0, resistance = 35, heartRateBpm = 121)
        }

        val events = SimulatedTelemetrySource(ride, TestClock(testScheduler)).events.toList()

        assertEquals(
            listOf(
                0.seconds to 120,
                500.milliseconds to 120,
                3.seconds to 180,
                3_500.milliseconds to 180,
            ),
            events.filterIsInstance<BikeReading>().map { it.at to it.watts },
        )
        assertEquals(listOf(118, 118, 118, 121), events.filterIsInstance<HrReading>().map { it.bpm })
    }

    @Test
    fun `a two-hour ride plays to the end without waiting in real time`() = runTest {
        val ride = simulatedRide {
            segment(2.hours, watts = 140, cadenceRpm = 85.0, resistance = 30, heartRateBpm = 125)
        }
        val wallClock = TimeSource.Monotonic.markNow()

        val last = SimulatedTelemetrySource(ride, TestClock(testScheduler)).events.toList().last()

        assertEquals(2.hours, last.at)
        assertTrue(wallClock.elapsedNow() < 30.seconds, "took ${wallClock.elapsedNow()} of real time")
    }
}
