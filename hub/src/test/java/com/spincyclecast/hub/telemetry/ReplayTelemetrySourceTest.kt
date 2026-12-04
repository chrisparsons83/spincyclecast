package com.spincyclecast.hub.telemetry

import com.spincyclecast.hub.storage.Sample
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class ReplayTelemetrySourceTest {

    @Test
    fun `replays a recorded ride's Samples a second at a time, keeping empty fields empty`() = runTest {
        val samples = listOf(
            Sample(rideId = 7, secondOffset = 0, watts = 100, cadenceRpm = 80.0, resistance = 20, heartRateBpm = 110),
            Sample(rideId = 7, secondOffset = 1, watts = null, cadenceRpm = null, resistance = null, heartRateBpm = null),
            Sample(rideId = 7, secondOffset = 2, watts = 120, cadenceRpm = 85.0, resistance = 25, heartRateBpm = 115),
        )

        val events = ReplayTelemetrySource({ samples }, TestClock(testScheduler)).events.toList()

        assertEquals(
            listOf(
                ConnectionChange(0.seconds, TelemetryDevice.Bike, ConnectionState.Connected),
                ConnectionChange(0.seconds, TelemetryDevice.HrStrap, ConnectionState.Connected),
                BikeReading(500.milliseconds, watts = 100, cadenceRpm = 80.0, resistance = 20),
                HrReading(500.milliseconds, bpm = 110),
                BikeReading(1_500.milliseconds, watts = null, cadenceRpm = null, resistance = null),
                HrReading(1_500.milliseconds, bpm = null),
                BikeReading(2_500.milliseconds, watts = 120, cadenceRpm = 85.0, resistance = 25),
                HrReading(2_500.milliseconds, bpm = 115),
                ConnectionChange(3.seconds, TelemetryDevice.Bike, ConnectionState.Disconnected),
                ConnectionChange(3.seconds, TelemetryDevice.HrStrap, ConnectionState.Disconnected),
            ),
            events,
        )
    }

    @Test
    fun `a ride recorded without the HR Strap replays only the bike's readings`() = runTest {
        val samples = listOf(
            Sample(rideId = 7, secondOffset = 0, watts = 100, cadenceRpm = 80.0, resistance = 20, heartRateBpm = null),
            Sample(rideId = 7, secondOffset = 1, watts = 110, cadenceRpm = 81.0, resistance = 21, heartRateBpm = null),
        )

        val events = ReplayTelemetrySource({ samples }, TestClock(testScheduler)).events.toList()

        assertEquals(
            listOf(
                ConnectionChange(0.seconds, TelemetryDevice.Bike, ConnectionState.Connected),
                BikeReading(500.milliseconds, watts = 100, cadenceRpm = 80.0, resistance = 20),
                BikeReading(1_500.milliseconds, watts = 110, cadenceRpm = 81.0, resistance = 21),
                ConnectionChange(2.seconds, TelemetryDevice.Bike, ConnectionState.Disconnected),
            ),
            events,
        )
    }

    @Test
    fun `the replay starts on the clock it was given and reads its Samples when collected`() = runTest {
        var reads = 0
        val clock = TestClock(testScheduler)
        delay(10.seconds)

        val events = ReplayTelemetrySource(
            {
                reads++
                listOf(Sample(rideId = 7, secondOffset = 0, watts = 100, cadenceRpm = 80.0, resistance = 20, heartRateBpm = null))
            },
            clock,
        ).events.toList()

        assertEquals(1, reads, "the source ride is read when the ride starts, not when the source is made")
        assertEquals(BikeReading(10_500.milliseconds, watts = 100, cadenceRpm = 80.0, resistance = 20), events[1])
    }
}
