package com.spincyclecast.hub.ride

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.spincyclecast.hub.RideHub
import com.spincyclecast.hub.RideHubState
import com.spincyclecast.hub.settings.HrBand
import com.spincyclecast.hub.storage.Ride
import com.spincyclecast.hub.storage.RideHubDatabase
import com.spincyclecast.hub.storage.RideMode
import com.spincyclecast.hub.storage.RideStatus
import com.spincyclecast.hub.storage.Sample
import com.spincyclecast.hub.storage.WorkoutFamily
import com.spincyclecast.hub.telemetry.SimulatedTelemetrySource
import com.spincyclecast.hub.telemetry.TestClock
import com.spincyclecast.hub.telemetry.TestWallClock
import com.spincyclecast.hub.telemetry.simulatedRide
import com.spincyclecast.hub.workout.CadenceBand
import com.spincyclecast.hub.workout.StepKind
import com.spincyclecast.hub.workout.WattBand
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** Cue timing and lockouts on simulated rides, driven by the test clock. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class SimulatedCueRideTest {

    private val dispatcher = StandardTestDispatcher()
    private val database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), RideHubDatabase::class.java)
        .setQueryCoroutineContext(dispatcher)
        .build()

    @AfterTest
    fun closeDatabase() = database.close()

    @Test
    fun `a Workout shows the knob hint and the knob cue once history has enough Samples`() = runTest(dispatcher) {
        seedRiddenHistory()
        val rideHub = rideHub(watts = 170, cadenceRpm = 85.0, resistance = 30, heartRateBpm = null)

        rideHub.startRide(RidePlan.Workout(WorkoutFamily.Endurance, lengthMinutes = 30, nudgeWatts = 0, shape = null), backgroundScope)
        val riding = assertIs<RideHubState.Riding>(rideHub.state.value)

        advanceTimeBy(10.seconds)
        runCurrent()
        assertNull(riding.ride.cue.value?.knobHint, "the first warm-up band is outside the learned watts")

        advanceTimeBy(6.minutes)
        runCurrent()
        val cue = riding.ride.cue.value!!
        assertEquals(StepKind.EnduranceBlock, cue.readout.kind)
        assertEquals(KnobHint(knob = 40, cadenceRpm = 85), cue.knobHint)
        assertEquals(Change.Knob(Direction.Up, 40), cue.change, "cadence is in band; the knob is below the hint")

        rideHub.endRide()
        runCurrent()
    }

    @Test
    fun `without enough history a step shows watts only and never guesses a knob`() = runTest(dispatcher) {
        val rideHub = rideHub(watts = 170, cadenceRpm = 85.0, resistance = 30, heartRateBpm = null)

        rideHub.startRide(RidePlan.Workout(WorkoutFamily.Endurance, lengthMinutes = 30, nudgeWatts = 0, shape = null), backgroundScope)
        val riding = assertIs<RideHubState.Riding>(rideHub.state.value)

        advanceTimeBy(6.minutes + 1.seconds)
        runCurrent()
        val cue = riding.ride.cue.value!!
        assertEquals(StepKind.EnduranceBlock, cue.readout.kind)
        assertNull(cue.knobHint)
        assertNull(cue.change)

        rideHub.endRide()
        runCurrent()
    }

    @Test
    fun `Endurance HR cues wait for the warm-up plus three minutes, then respect the 90-second lockout`() = runTest(dispatcher) {
        val rideHub = rideHub(watts = 200, cadenceRpm = 85.0, resistance = 40, heartRateBpm = 150)

        rideHub.startRide(RidePlan.Workout(WorkoutFamily.Endurance, lengthMinutes = 30, nudgeWatts = 0, shape = null), backgroundScope)
        val riding = assertIs<RideHubState.Riding>(rideHub.state.value)

        advanceTimeBy(9.minutes)
        runCurrent()
        assertNull(riding.ride.cue.value?.change, "9:00 is the first cue second, not before")

        advanceTimeBy(1.seconds)
        runCurrent()
        assertIs<Change.HeartRate>(riding.ride.cue.value?.change, "the first HR cue at 9:00")

        advanceTimeBy(14.seconds)
        runCurrent()
        assertIs<Change.HeartRate>(riding.ride.cue.value?.change, "the cue stays up for 15 s")

        advanceTimeBy(1.seconds)
        runCurrent()
        assertNull(riding.ride.cue.value?.change, "the cue goes away")

        advanceTimeBy(74.seconds)
        runCurrent()
        assertNull(riding.ride.cue.value?.change, "no repeat during the 90-second lockout")

        advanceTimeBy(1.seconds)
        runCurrent()
        assertIs<Change.HeartRate>(riding.ride.cue.value?.change, "a reminder 90 s after the cue")

        rideHub.endRide()
        runCurrent()
    }

    private suspend fun seedRiddenHistory() {
        val historyId = database.rides().insert(
            Ride(
                startedAt = java.time.Instant.EPOCH,
                timeZone = "UTC",
                mode = RideMode.FreeRide,
                status = RideStatus.Complete,
            ),
        )
        val samples = List(10) { Sample(historyId, it, watts = 150, cadenceRpm = 85.0, resistance = 30, heartRateBpm = null) } +
            List(10) { Sample(historyId, 10 + it, watts = 175, cadenceRpm = 85.0, resistance = 35, heartRateBpm = null) } +
            List(10) { Sample(historyId, 20 + it, watts = 200, cadenceRpm = 85.0, resistance = 40, heartRateBpm = null) }
        samples.forEach { database.rides().insert(it) }
    }

    private fun TestScope.rideHub(watts: Int, cadenceRpm: Double, resistance: Int, heartRateBpm: Int?): RideHub {
        val clock = TestClock(testScheduler)
        val script = simulatedRide {
            segment(6.minutes, watts = watts, cadenceRpm = cadenceRpm, resistance = resistance, heartRateBpm = heartRateBpm)
            segment(24.minutes, watts = watts, cadenceRpm = cadenceRpm, resistance = resistance, heartRateBpm = heartRateBpm)
        }
        return RideHub(
            { SimulatedTelemetrySource(script, clock) }, clock, TestWallClock(testScheduler), database.rides(), backgroundScope,
            steadyWatts = { 200 },
            hrBand = { HrBand.Default },
        )
    }
}
