package com.spincyclecast.hub.ride

import com.spincyclecast.hub.storage.Sample
import com.spincyclecast.hub.telemetry.ConnectionState
import com.spincyclecast.hub.telemetry.SimulatedRide
import com.spincyclecast.hub.telemetry.SimulatedTelemetrySource
import com.spincyclecast.hub.telemetry.TelemetryDevice
import com.spincyclecast.hub.telemetry.TestClock
import com.spincyclecast.hub.telemetry.simulatedRide
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class RideRecorderTest {

    private class RecordingAlerter : RideAlerter {
        val warnings = mutableListOf<Set<TelemetryDevice>>()

        override fun signalLost(sources: Set<TelemetryDevice>) {
            warnings += sources
        }
    }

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
    fun `a bike Signal Lost counts down 10 s, auto-pauses the ride, and resumes when the bike comes back`() = runTest {
        val clock = TestClock(testScheduler)
        val alerter = RecordingAlerter()
        val recorder = RideRecorder(
            SimulatedTelemetrySource(
                simulatedRide {
                    segment(5.seconds, watts = 150, cadenceRpm = 85.0, resistance = 30, heartRateBpm = 120)
                    segment(20.seconds, watts = null, cadenceRpm = 0.0, resistance = 0, heartRateBpm = 120)
                    segment(10.seconds, watts = 150, cadenceRpm = 85.0, resistance = 30, heartRateBpm = 120)
                },
                clock,
            ),
            clock,
            alerter,
        )
        val samples = mutableListOf<Sample>()
        backgroundScope.launch { recorder.record(8) { samples += it } }

        ride(9.seconds)
        assertTrue(recorder.signal.value.bikeLost)
        assertTrue(recorder.signal.value.bikeAutoPauseInSeconds in 8..10, "the countdown starts at 10 s")
        assertFalse(recorder.paused.value, "the clock keeps running during the countdown")
        assertEquals(null, recorder.live.value.watts)
        assertEquals(120, recorder.live.value.heartRateBpm)
        assertEquals(listOf(setOf(TelemetryDevice.Bike)), alerter.warnings)
        assertEquals(null, samples.single { it.secondOffset == 8 }.watts, "stored Samples keep the missing seconds empty")

        ride(6.seconds)
        assertTrue(recorder.signal.value.bikeAutoPauseInSeconds in 2..4)
        assertFalse(recorder.paused.value)

        ride(4.seconds)
        assertTrue(recorder.paused.value)
        assertTrue(recorder.signal.value.autoPaused)
        assertEquals(null, recorder.signal.value.bikeAutoPauseInSeconds)
        assertEquals(17, recorder.secondsRidden.value, "the clock ran to about 17 s ridden before pausing")

        ride(5.seconds)
        assertTrue(recorder.paused.value, "the ride stays paused while the bike is gone")
        assertEquals(17, recorder.secondsRidden.value)

        ride(2.seconds)
        assertFalse(recorder.paused.value, "the bike came back at 25 s")
        assertFalse(recorder.signal.value.autoPaused)
        assertTrue(recorder.signal.value.bikeBack)
        assertEquals(150, recorder.live.value.watts)
        assertEquals(listOf(setOf(TelemetryDevice.Bike)), alerter.warnings, "coming back is not another warning")

        ride(3.seconds)
        assertFalse(recorder.signal.value.bikeBack, "the back message is brief")
    }

    @Test
    fun `an HR Strap that stops sending is Signal Lost after about 3 s, clears HR and warns, while the ride carries on and the HR comes back`() = runTest {
        val clock = TestClock(testScheduler)
        val alerter = RecordingAlerter()
        val recorder = RideRecorder(
            SimulatedTelemetrySource(
                simulatedRide {
                    segment(5.seconds, watts = 150, cadenceRpm = 85.0, resistance = 30, heartRateBpm = 120)
                    segment(5.seconds, watts = 150, cadenceRpm = 85.0, resistance = 30, heartRateBpm = null)
                    segment(5.seconds, watts = 150, cadenceRpm = 85.0, resistance = 30, heartRateBpm = 120)
                },
                clock,
            ),
            clock,
            alerter,
        )
        val samples = mutableListOf<Sample>()
        backgroundScope.launch { recorder.record(7) { samples += it } }

        ride(5.seconds)
        assertFalse(recorder.signal.value.hrStrapLost, "the strap kept sending through 4 s")

        ride(3.seconds)
        assertTrue(recorder.signal.value.hrStrapLost, "by 8 s it has been over 3 s without an HR value")
        assertEquals(false, recorder.signal.value.bikeLost)
        assertEquals(null, recorder.live.value.heartRateBpm)
        assertEquals(150, recorder.live.value.watts)
        assertEquals(false, recorder.paused.value)
        assertEquals(listOf(setOf(TelemetryDevice.HrStrap)), alerter.warnings)
        assertEquals(null, samples.last().heartRateBpm)
        assertEquals(150, samples.last().watts)

        ride(4.seconds)
        assertEquals(false, recorder.signal.value.hrStrapLost)
        assertTrue(recorder.signal.value.hrStrapBack, "the bar says the strap is back")
        assertEquals(120, recorder.live.value.heartRateBpm)
        assertEquals(listOf(setOf(TelemetryDevice.HrStrap)), alerter.warnings, "coming back is not another warning")

        ride(3.seconds)
        assertFalse(recorder.signal.value.hrStrapBack, "the back message is brief")
    }
}
