package com.spincyclecast.hub.tv

import android.content.Context
import androidx.compose.ui.graphics.toArgb
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.spincyclecast.design.Palette
import com.spincyclecast.hub.RideHub
import com.spincyclecast.hub.RideHubState
import com.spincyclecast.hub.ride.RideInProgress
import com.spincyclecast.hub.ride.RidePlan
import com.spincyclecast.hub.settings.HrBand
import com.spincyclecast.hub.signalBannerText
import com.spincyclecast.hub.stepNameRes
import com.spincyclecast.hub.storage.Ride
import com.spincyclecast.hub.storage.RideHubDatabase
import com.spincyclecast.hub.storage.RideMode
import com.spincyclecast.hub.storage.RideStatus
import com.spincyclecast.hub.storage.Sample
import com.spincyclecast.hub.storage.WorkoutFamily
import com.spincyclecast.hub.telemetry.SimulatedRide
import com.spincyclecast.hub.telemetry.SimulatedTelemetrySource
import com.spincyclecast.hub.telemetry.TestClock
import com.spincyclecast.hub.telemetry.TestWallClock
import com.spincyclecast.hub.telemetry.simulatedRide
import com.spincyclecast.shared.CurrentStep
import com.spincyclecast.shared.Fit
import com.spincyclecast.shared.HubMessage
import com.spincyclecast.shared.NextStep
import com.spincyclecast.shared.OverlayStep
import com.spincyclecast.shared.WattRange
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
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** What the Telemetry Overlay's cards are sent each second of simulated rides, driven by the test clock. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class OverlayFrameRideTest {

    private val dispatcher = StandardTestDispatcher()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val database = Room.inMemoryDatabaseBuilder(context, RideHubDatabase::class.java)
        .setQueryCoroutineContext(dispatcher)
        .build()
    private val stepName = { kind: com.spincyclecast.hub.workout.StepKind -> context.getString(stepNameRes(kind)) }

    @AfterTest
    fun closeDatabase() = database.close()

    /** 200 W Steady Watts nudged down 20 W: a warm-up of 99–117, 117–135 and 144–162 W, then a block of 171–189 W. */
    private val endurance = RidePlan.Workout(WorkoutFamily.Endurance, lengthMinutes = 30, nudgeWatts = -20, shape = null)
    private val enduranceScript = simulatedRide {
        segment(2.minutes, watts = 108, cadenceRpm = 85.0, resistance = 20, heartRateBpm = 110)
        segment(2.minutes, watts = 126, cadenceRpm = 85.0, resistance = 22, heartRateBpm = 115)
        segment(2.minutes, watts = 153, cadenceRpm = 85.0, resistance = 26, heartRateBpm = 120)
        segment(18.minutes, watts = 180, cadenceRpm = 98.0, resistance = 30, heartRateBpm = 124)
        segment(1.minutes, watts = 200, cadenceRpm = 92.0, resistance = 32, heartRateBpm = 130)
        segment(6.minutes, watts = 108, cadenceRpm = 82.0, resistance = 20, heartRateBpm = 112)
    }

    @Test
    fun `a Workout's frame carries the step, its band, the next step and each number against its target`() = runTest(dispatcher) {
        val ride = startRide(enduranceScript, endurance)

        assertEquals(
            HubMessage.OverlayFrame(
                watts = 108,
                wattsFit = Fit.In,
                averageWatts = 108,
                step = CurrentStep("Warm-up 1/3", index = 0, WattRange(99, 117), secondsLeft = 59),
                nextStep = NextStep("Warm-up 2/3", WattRange(117, 135), lengthSeconds = 120),
                knob = 20,
                cadenceRpm = 85,
                cadenceFit = Fit.In,
                heartRateBpm = 110,
                heartRateFit = Fit.Under,
                // 61 s at 108 W is 6.6 kJ, about 7 kcal.
                kcal = 7,
                elapsedSeconds = 61,
                remainingSeconds = 1739,
            ),
            frameAfter(ride, 61.seconds),
        )

        val block = frameAfter(ride, 10.minutes - 61.seconds)
        assertEquals(CurrentStep("Endurance", index = 3, WattRange(171, 189), secondsLeft = 900), block.step)
        assertEquals(NextStep("Cool-down", WattRange(99, 117), lengthSeconds = 300), block.nextStep)
        assertEquals(Fit.In, block.wattsFit)
        assertEquals(Fit.Over, block.cadenceFit, "98 rpm is over the 80–95 rpm band")
        assertEquals(Fit.In, block.heartRateFit)

        val hardMinute = frameAfter(ride, 24.minutes + 30.seconds - 10.minutes)
        assertEquals(200, hardMinute.watts)
        assertEquals(Fit.Over, hardMinute.wattsFit)
        assertEquals(Fit.Over, hardMinute.heartRateFit, "130 bpm is over the 118–128 bpm Endurance HR band")

        val done = frameAfter(ride, 30.minutes - 24.minutes - 30.seconds)
        assertEquals(null, done.step, "the Workout's steps are done")
        assertEquals(0, done.remainingSeconds)
        ride.end()
    }

    @Test
    fun `the frame's watts are a 3-second average`() = runTest(dispatcher) {
        val ride = startRide(enduranceScript, endurance)

        // The last three seconds were ridden at 108, 108 and 126 W.
        val frame = frameAfter(ride, 2.minutes + 1.seconds)

        assertEquals(114, frame.watts)
        assertEquals(Fit.Under, frame.wattsFit, "114 W is under the second warm-up step's 117–135 W")
        ride.end()
    }

    @Test
    fun `the Bike card's knob and cadence hints come from the rider's own Samples, and the knob is coloured on its side of the hint`() = runTest(dispatcher) {
        seedRiddenHistory()
        val script = simulatedRide { segment(30.minutes, watts = 170, cadenceRpm = 85.0, resistance = 30) }
        val ride = startRide(script, RidePlan.Workout(WorkoutFamily.Endurance, lengthMinutes = 30, nudgeWatts = 0, shape = null))

        val frame = frameAfter(ride, 6.minutes + 1.seconds)

        assertEquals(WattRange(190, 210), frame.step?.watts)
        assertEquals(30, frame.knob)
        assertEquals(40, frame.knobHint)
        assertEquals(85, frame.cadenceHintRpm)
        assertEquals(Fit.Under, frame.knobFit, "under the band with the knob below the hint: turn it up")
        assertEquals(Fit.In, frame.cadenceFit)
        assertEquals(null, frame.heartRateFit, "no HR Strap")
        ride.end()
    }

    @Test
    fun `a Free Ride's frame has no step, no targets and no remaining time`() = runTest(dispatcher) {
        val script = simulatedRide { segment(10.minutes, watts = 150, cadenceRpm = 85.0, resistance = 30, heartRateBpm = 140) }
        val ride = startRide(script, RidePlan.FreeRide)

        assertEquals(
            HubMessage.OverlayFrame(
                watts = 150,
                averageWatts = 150,
                knob = 30,
                cadenceRpm = 85,
                heartRateBpm = 140,
                // 120 s at 150 W is 18 kJ, about 18 kcal.
                kcal = 18,
                elapsedSeconds = 120,
            ),
            frameAfter(ride, 2.minutes),
        )
        assertEquals(emptyList(), overlaySteps(ride))
        ride.end()
    }

    @Test
    fun `ride start sends the Workout's steps coloured by intensity for the mini profile`() = runTest(dispatcher) {
        val ride = startRide(enduranceScript, endurance)

        val steps = overlaySteps(ride)

        assertEquals(
            listOf(0 to 120, 120 to 240, 240 to 360, 360 to 1500, 1500 to 1800),
            steps.map { it.startSecond to it.endSecond },
        )
        assertEquals(WattRange(171, 189), steps[3].watts)
        // The block sits at exactly Steady Watts, the yellow of the step profiles.
        // The main block is ridden at Steady Watts, so it takes the scale's colour for exactly 1.0.
        val atSteadyWatts = Palette.IntensityStops.single { (fraction, _) -> fraction == 1.0 }.second
        assertEquals(OverlayStep(360, 1500, WattRange(171, 189), colorArgb = atSteadyWatts.toArgb()), steps[3])
        ride.end()
    }

    private suspend fun TestScope.startRide(script: SimulatedRide, plan: RidePlan): RideInProgress {
        val clock = TestClock(testScheduler)
        val rideHub = RideHub(
            { SimulatedTelemetrySource(script, clock) }, clock, TestWallClock(testScheduler), database.rides(), backgroundScope,
            steadyWatts = { 200 },
            hrBand = { HrBand(118, 128) },
        )
        rideHub.startRide(plan, backgroundScope)
        return assertIs<RideHubState.Riding>(rideHub.state.value).ride
    }

    private fun TestScope.frameAfter(ride: RideInProgress, time: Duration): HubMessage.OverlayFrame {
        advanceTimeBy(time)
        runCurrent()
        return overlayFrame(ride, stepName) { signalBannerText(it, context.resources) }
    }

    private suspend fun seedRiddenHistory() {
        val historyId = database.rides().insert(
            Ride(startedAt = java.time.Instant.EPOCH, timeZone = "UTC", mode = RideMode.FreeRide, status = RideStatus.Complete),
        )
        val samples = List(10) { Sample(historyId, it, watts = 150, cadenceRpm = 85.0, resistance = 30, heartRateBpm = null) } +
            List(10) { Sample(historyId, 10 + it, watts = 175, cadenceRpm = 85.0, resistance = 35, heartRateBpm = null) } +
            List(10) { Sample(historyId, 20 + it, watts = 200, cadenceRpm = 85.0, resistance = 40, heartRateBpm = null) }
        samples.forEach { database.rides().insert(it) }
    }
}
