package com.spincyclecast.hub.ride

import com.spincyclecast.hub.storage.Sample
import com.spincyclecast.hub.telemetry.ConnectionState
import com.spincyclecast.hub.telemetry.SimulatedRide
import com.spincyclecast.hub.telemetry.SimulatedTelemetrySource
import com.spincyclecast.hub.telemetry.TestClock
import com.spincyclecast.hub.telemetry.simulatedRide
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class RideRecorderTest {

    private fun TestScope.record(ride: SimulatedRide, rideId: Long = 7): Pair<RideRecorder, List<Sample>> {
        val recorder = RideRecorder(SimulatedTelemetrySource(ride, TestClock(testScheduler)), TestClock(testScheduler))
        val samples = mutableListOf<Sample>()
        backgroundScope.launch { recorder.record(rideId) { samples += it } }
        return recorder to samples
    }

    private fun TestScope.ride(time: Duration) {
        advanceTimeBy(time)
        runCurrent()
    }

    @Test
    fun `writes one Sample a second with the latest value of each field`() = runTest {
        val (_, samples) = record(
            simulatedRide {
                segment(3.seconds, watts = 100, cadenceRpm = 80.0, resistance = 20, heartRateBpm = 110)
                segment(3.seconds, watts = 200, cadenceRpm = 92.5, resistance = 41, heartRateBpm = 138)
            },
        )

        ride(5.seconds)

        assertEquals(
            listOf(
                Sample(7, 0, watts = 100, cadenceRpm = 80.0, resistance = 20, heartRateBpm = 110),
                Sample(7, 1, watts = 100, cadenceRpm = 80.0, resistance = 20, heartRateBpm = 110),
                Sample(7, 2, watts = 100, cadenceRpm = 80.0, resistance = 20, heartRateBpm = 110),
                Sample(7, 3, watts = 200, cadenceRpm = 92.5, resistance = 41, heartRateBpm = 138),
                Sample(7, 4, watts = 200, cadenceRpm = 92.5, resistance = 41, heartRateBpm = 138),
            ),
            samples,
        )
    }

    @Test
    fun `a value older than about 3 s is stored empty`() = runTest {
        // The strap stays connected but stops sending after 2 s.
        val (_, samples) = record(
            simulatedRide {
                segment(2.seconds, watts = 150, cadenceRpm = 85.0, resistance = 30, heartRateBpm = 120)
                segment(6.seconds, watts = 150, cadenceRpm = 85.0, resistance = 30, heartRateBpm = null)
            },
        )

        ride(8.seconds)

        assertEquals(listOf(120, 120, 120, 120, null, null, null, null), samples.map { it.heartRateBpm })
        assertEquals(List(8) { 150 }, samples.map { it.watts })
    }

    @Test
    fun `when a device disconnects its fields are empty at once, and Samples carry on`() = runTest {
        val (_, samples) = record(
            simulatedRide {
                segment(2.seconds, watts = 150, cadenceRpm = 85.0, resistance = 30, heartRateBpm = 120)
            },
        )

        ride(4.seconds)

        assertEquals(
            listOf(
                Sample(7, 2, watts = null, cadenceRpm = null, resistance = null, heartRateBpm = null),
                Sample(7, 3, watts = null, cadenceRpm = null, resistance = null, heartRateBpm = null),
            ),
            samples.drop(2),
        )
    }

    @Test
    fun `shows live watts, cadence, resistance and HR as the ride plays, clearing them when a device disconnects`() = runTest {
        val (recorder, _) = record(
            simulatedRide {
                segment(1.minutes, watts = 100, cadenceRpm = 80.0, resistance = 20, heartRateBpm = 110)
                segment(2.minutes, watts = 210, cadenceRpm = 92.5, resistance = 41, heartRateBpm = 138)
            },
        )

        ride(90.seconds)
        assertEquals(
            LiveNumbers(
                watts = 210, cadenceRpm = 92.5, resistance = 41, heartRateBpm = 138,
                bike = ConnectionState.Connected, hrStrap = ConnectionState.Connected,
            ),
            recorder.live.value,
        )

        ride(91.seconds)
        assertEquals(LiveNumbers(bike = ConnectionState.Disconnected, hrStrap = ConnectionState.Disconnected), recorder.live.value)
    }

    @Test
    fun `a ride without the HR Strap shows no HR and the strap as disconnected`() = runTest {
        val (recorder, _) = record(simulatedRide { segment(5.minutes, watts = 150, cadenceRpm = 85.0, resistance = 30) })

        ride(2.minutes)

        assertEquals(
            LiveNumbers(watts = 150, cadenceRpm = 85.0, resistance = 30, bike = ConnectionState.Connected),
            recorder.live.value,
        )
    }

    @Test
    fun `counts the seconds ridden as it records`() = runTest {
        val (recorder, _) = record(
            simulatedRide { segment(90.seconds, watts = 150, cadenceRpm = 85.0, resistance = 30) },
        )

        ride(75.seconds)

        assertEquals(75, recorder.secondsRidden.value)
    }

    @Test
    fun `pausing stops the clock and writes no Samples until the rider resumes`() = runTest {
        val (recorder, samples) = record(
            simulatedRide { segment(10.minutes, watts = 150, cadenceRpm = 85.0, resistance = 30) },
        )

        ride(3.seconds)
        recorder.pause()
        ride(10.seconds)

        assertEquals(true, recorder.paused.value)
        assertEquals(3, recorder.secondsRidden.value)
        assertEquals(listOf(0, 1, 2), samples.map { it.secondOffset })

        recorder.resume()
        ride(2.seconds)

        assertEquals(false, recorder.paused.value)
        assertEquals(5, recorder.secondsRidden.value)
        assertEquals(listOf(0, 1, 2, 3, 4), samples.map { it.secondOffset })
    }
}
