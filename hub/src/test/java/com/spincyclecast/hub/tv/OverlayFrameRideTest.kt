package com.spincyclecast.hub.tv

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.spincyclecast.hub.RideHub
import com.spincyclecast.hub.RideHubState
import com.spincyclecast.hub.ride.RideInProgress
import com.spincyclecast.hub.ride.RidePlan
import com.spincyclecast.hub.ride.measuredSamples
import com.spincyclecast.hub.ride.steadySamples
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
import com.spincyclecast.hub.workout.WorkoutShape
import com.spincyclecast.shared.BpmBand
import com.spincyclecast.shared.CurrentStep
import com.spincyclecast.shared.Fit
import com.spincyclecast.shared.HubMessage
import com.spincyclecast.shared.NextStep
import com.spincyclecast.shared.OverlayStep
import com.spincyclecast.shared.RpmBand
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
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** What the Telemetry Overlay's tiles are sent each second of simulated rides, driven by the test clock. */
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

    /** 200 W Steady Watts nudged down 20 W: a warm-up of 108–126 W, a block of 171–189 W, then a cool-down of 108–126 W. */
    private val endurance = RidePlan.Workout(WorkoutFamily.Endurance, lengthMinutes = 30, nudgeWatts = -20, shape = null)
    private val enduranceScript = simulatedRide {
        segment(2.minutes, watts = 108, cadenceRpm = 65.0, resistance = 20, heartRateBpm = 110)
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
                recentWatts = List(30) { 108 },
                step = CurrentStep("Warm-up", secondsLeft = 59),
                nextStep = NextStep("Endurance", WattRange(171, 189), lengthSeconds = 1560),
                knob = 20,
                cadenceRpm = 65,
                cadenceBand = RpmBand(60, 70),
                cadenceFit = Fit.In,
                heartRateBpm = 110,
                recentHeartRates = List(30) { 110 },
                enduranceHrBand = BpmBand(118, 128),
                heartRateFit = Fit.Under,
                // 61 s at 108 W is 6.6 kJ, about 7 kcal.
                kcal = 7,
                elapsedSeconds = 61,
                remainingSeconds = 1739,
            ),
            frameAfter(ride, 61.seconds),
        )

        val block = frameAfter(ride, 10.minutes - 61.seconds)
        assertEquals(CurrentStep("Endurance", secondsLeft = 1080), block.step)
        assertEquals(NextStep("Cool-down", WattRange(108, 126), lengthSeconds = 120), block.nextStep)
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
        assertEquals(listOf(108, 108, 114), frame.recentWatts.takeLast(3), "each second as it stood")
        ride.end()
    }

    @Test
    fun `in a warm-up or cool-down, cadence shows as in band while the watts shown are in band`() = runTest(dispatcher) {
        // Everything at 58 rpm, under the warm-up's and cool-down's 60–70 and the block's 80–95 rpm.
        val script = simulatedRide {
            segment(20.seconds, watts = 117, cadenceRpm = 58.0, resistance = 20)
            segment(20.seconds, watts = 90, cadenceRpm = 58.0, resistance = 18)
            segment(22.seconds, watts = 117, cadenceRpm = 58.0, resistance = 20)
            segment(1.seconds, watts = 135, cadenceRpm = 58.0, resistance = 22)
            segment(27.minutes, watts = 180, cadenceRpm = 58.0, resistance = 30)
            segment(3.minutes, watts = 117, cadenceRpm = 58.0, resistance = 20)
        }
        val ride = startRide(script, endurance)

        assertEquals(Fit.In, frameAfter(ride, 10.seconds).cadenceFit, "warm-up, watts in band")
        assertEquals(Fit.Under, frameAfter(ride, 20.seconds).cadenceFit, "warm-up, watts under the band")
        val spike = frameAfter(ride, 33.seconds)
        assertEquals(123, spike.watts)
        assertEquals(Fit.In, spike.cadenceFit, "the watts shown are in band, though this second's 135 W are not")

        val block = frameAfter(ride, 10.minutes - 63.seconds)
        assertEquals(Fit.In, block.wattsFit)
        assertEquals(Fit.Under, block.cadenceFit, "the block judges cadence against its own band")

        assertEquals(Fit.In, frameAfter(ride, 19.minutes).cadenceFit, "cool-down, watts in band")
        ride.end()
    }

    @Test
    fun `an Intervals Workout's warm-up is numbered as two steps`() = runTest(dispatcher) {
        val intervals = RidePlan.Workout(WorkoutFamily.Intervals, lengthMinutes = 30, nudgeWatts = 0, shape = WorkoutShape.ShortIntervals)
        val ride = startRide(enduranceScript, intervals)

        assertEquals("Warm-up 1/2", frameAfter(ride, 1.seconds).step?.name)
        assertEquals("Warm-up 2/2", frameAfter(ride, 2.minutes).step?.name)
        assertEquals("Interval 1/5", frameAfter(ride, 3.minutes).step?.name)
        ride.end()
    }

    @Test
    fun `the knob hint comes from the rider's own Samples, and the knob needs turning only on its side of the hint`() = runTest(dispatcher) {
        seedRiddenHistory()
        val script = simulatedRide { segment(30.minutes, watts = 170, cadenceRpm = 85.0, resistance = 30) }
        val ride = startRide(script, RidePlan.Workout(WorkoutFamily.Endurance, lengthMinutes = 30, nudgeWatts = 0, shape = null))

        val frame = frameAfter(ride, 6.minutes + 1.seconds)

        assertEquals(30, frame.knob)
        assertEquals(40, frame.knobHint)
        assertEquals(Fit.Under, frame.knobFit, "under the band with the knob below the hint: turn it up")
        assertEquals(Fit.In, frame.cadenceFit)
        assertEquals(null, frame.heartRateFit, "no HR Strap")
        ride.end()
    }

    @Test
    fun `a matched step's frame carries the Cadence Band at the knob, and marks cadence only where it would be cued`() = runTest(dispatcher) {
        seedRide(WorkoutFamily.Intervals, measuredSamples())
        // The first interval starts at 5 minutes; 200 W Steady Watts would be past the measured curve.
        val script = simulatedRide {
            segment(5.minutes + 10.seconds, watts = 130, cadenceRpm = 80.0, resistance = 32)
            segment(10.seconds, watts = 187, cadenceRpm = 103.0, resistance = 32)
            segment(10.seconds, watts = 160, cadenceRpm = 96.0, resistance = 32)
            segment(10.seconds, watts = 160, cadenceRpm = 108.0, resistance = 32)
            segment(5.seconds, watts = 160, cadenceRpm = 96.0, resistance = 36)
            segment(30.minutes, watts = 160, cadenceRpm = 96.0, resistance = 32)
        }
        val ride = startRide(script, shortIntervals, steadyWatts = 130)

        val onTarget = frameAfter(ride, 5.minutes + 19.seconds)
        assertEquals(CurrentStep("Interval 1/5", secondsLeft = 41), onTarget.step)
        assertEquals(RpmBand(99, 106), onTarget.cadenceBand)
        assertEquals(Fit.In, onTarget.cadenceFit)
        assertEquals(null, onTarget.knobHint)
        assertEquals(null, onTarget.knobFit)

        assertEquals(Fit.Under, frameAfter(ride, 10.seconds).cadenceFit, "160 W at 96 rpm: spin up")
        assertEquals(Fit.In, frameAfter(ride, 10.seconds).cadenceFit, "160 W at 108 rpm: spinning down would not help")

        val unlearned = frameAfter(ride, 5.seconds)
        assertEquals(36, unlearned.knob)
        assertEquals(null, unlearned.cadenceBand, "nothing is learned at knob 36")
        assertEquals(null, unlearned.cadenceFit)

        assertEquals(RpmBand(99, 106), frameAfter(ride, 5.seconds).cadenceBand, "back at a learned knob")
        ride.end()
    }

    @Test
    fun `turning the knob while paused moves the Cadence Band`() = runTest(dispatcher) {
        seedRide(WorkoutFamily.Intervals, measuredSamples())
        val script = simulatedRide {
            segment(5.minutes + 10.seconds, watts = 187, cadenceRpm = 103.0, resistance = 32)
            segment(10.seconds, watts = 0, cadenceRpm = 0.0, resistance = 36)
            segment(30.minutes, watts = 0, cadenceRpm = 0.0, resistance = 32)
        }
        val ride = startRide(script, shortIntervals, steadyWatts = 130)
        assertEquals(RpmBand(99, 106), frameAfter(ride, 5.minutes + 5.seconds).cadenceBand)
        ride.pause()

        val turned = frameAfter(ride, 10.seconds)
        assertEquals(36, turned.knob)
        assertEquals(null, turned.cadenceBand, "nothing is learned at knob 36")
        assertEquals(null, ride.cue.value?.cadenceBand, "nor on the Ride Screen")

        assertEquals(RpmBand(99, 106), frameAfter(ride, 10.seconds).cadenceBand, "back at a learned knob")
        ride.end()
    }

    @Test
    fun `later Endurance riding, however much, doesn't push out the fast riding a Cadence Band was learned from`() = runTest(dispatcher) {
        seedRide(WorkoutFamily.Intervals, measuredSamples())
        repeat(20) { seedRide(WorkoutFamily.Endurance, steadySamples(85, 135.2, steadySeconds = 3596)) }
        val script = simulatedRide { segment(30.minutes, watts = 187, cadenceRpm = 103.0, resistance = 32) }
        val ride = startRide(script, shortIntervals, steadyWatts = 130)

        assertEquals(RpmBand(99, 106), frameAfter(ride, 5.minutes + 1.seconds).cadenceBand)
        ride.end()
    }

    @Test
    fun `a Free Ride's frame has no step, no targets and no remaining time`() = runTest(dispatcher) {
        val script = simulatedRide { segment(10.minutes, watts = 150, cadenceRpm = 85.0, resistance = 30, heartRateBpm = 140) }
        val ride = startRide(script, RidePlan.FreeRide)

        assertEquals(
            HubMessage.OverlayFrame(
                watts = 150,
                recentWatts = List(30) { 150 },
                knob = 30,
                cadenceRpm = 85,
                heartRateBpm = 140,
                recentHeartRates = List(30) { 140 },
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
    fun `ride start sends the Workout's steps with their watt bands for the Watts Guide`() = runTest(dispatcher) {
        val ride = startRide(enduranceScript, endurance)

        assertEquals(
            listOf(
                OverlayStep(0, 120, WattRange(108, 126)),
                OverlayStep(120, 1680, WattRange(171, 189)),
                OverlayStep(1680, 1800, WattRange(108, 126)),
            ),
            overlaySteps(ride),
        )
        ride.end()
    }

    @Test
    fun `the first seconds of a ride carry only the seconds ridden so far`() = runTest(dispatcher) {
        val script = simulatedRide {
            segment(1.seconds, watts = 90, cadenceRpm = 80.0, resistance = 30, heartRateBpm = 100)
            segment(1.seconds, watts = 120, cadenceRpm = 80.0, resistance = 30, heartRateBpm = 101)
            segment(1.minutes, watts = 150, cadenceRpm = 80.0, resistance = 30, heartRateBpm = 102)
        }
        val ride = startRide(script, RidePlan.FreeRide)

        assertEquals(emptyList(), frameAfter(ride, 500.milliseconds).recentWatts)
        val fourth = frameAfter(ride, 4.seconds)

        // Samples of 90, 120, 150 and 150 W, each second averaged with up to two before it.
        assertEquals(listOf(90, 105, 120, 140), fourth.recentWatts)
        assertEquals(140, fourth.watts)
        assertEquals(listOf(100, 101, 102, 102), fourth.recentHeartRates)
        ride.end()
    }

    @Test
    fun `mid-ride the frame carries the last 30 seconds and no more, oldest first`() = runTest(dispatcher) {
        val script = simulatedRide {
            segment(40.seconds, watts = 100, cadenceRpm = 80.0, resistance = 30, heartRateBpm = 110)
            segment(1.minutes, watts = 160, cadenceRpm = 80.0, resistance = 30, heartRateBpm = 120)
        }
        val ride = startRide(script, RidePlan.FreeRide)

        val frame = frameAfter(ride, 50.seconds + 500.milliseconds)

        assertEquals(List(20) { 100 } + listOf(120, 140) + List(8) { 160 }, frame.recentWatts)
        assertEquals(List(20) { 110 } + List(10) { 120 }, frame.recentHeartRates)
        ride.end()
    }

    @Test
    fun `the last 30 seconds hold still through a Pause and carry on after it with no gap`() = runTest(dispatcher) {
        val script = simulatedRide {
            segment(10.seconds, watts = 100, cadenceRpm = 80.0, resistance = 30, heartRateBpm = 110)
            segment(20.seconds, watts = 0, cadenceRpm = 0.0, resistance = 30, heartRateBpm = 90)
            segment(1.minutes, watts = 160, cadenceRpm = 80.0, resistance = 30, heartRateBpm = 120)
        }
        val ride = startRide(script, RidePlan.FreeRide)
        frameAfter(ride, 9.seconds + 500.milliseconds)
        ride.pause()

        val paused = frameAfter(ride, 15.seconds)
        assertEquals(List(9) { 100 }, paused.recentWatts)
        assertEquals(List(9) { 110 }, paused.recentHeartRates)
        assertEquals(paused.recentWatts.last(), paused.watts)

        advanceTimeBy(10.seconds)
        ride.resume()
        val resumed = frameAfter(ride, 3.seconds)
        assertEquals(List(9) { 100 } + listOf(120, 140, 160), resumed.recentWatts)
        assertEquals(List(9) { 110 } + List(3) { 120 }, resumed.recentHeartRates)
        ride.end()
    }

    @Test
    fun `each second of a Signal Lost is an empty entry, and the newest entry is always the watts shown`() = runTest(dispatcher) {
        val script = simulatedRide {
            segment(10.seconds, watts = 100, cadenceRpm = 80.0, resistance = 30, heartRateBpm = 110)
            segment(8.seconds, watts = null, cadenceRpm = 0.0, resistance = 0)
            segment(1.minutes, watts = 160, cadenceRpm = 80.0, resistance = 30, heartRateBpm = 120)
        }
        val ride = startRide(script, RidePlan.FreeRide)

        val lost = buildList {
            repeat(170) {
                val frame = frameAfter(ride, 100.milliseconds)
                if (frame.recentWatts.isNotEmpty()) assertEquals(frame.watts, frame.recentWatts.last(), "at $frame")
                add(frame)
            }
        }.last()
        assertTrue(lost.bikeLost && lost.heartRateLost)
        assertEquals(null, lost.recentWatts.last())
        assertEquals(null, lost.recentHeartRates.last())

        val back = frameAfter(ride, 5.seconds)
        assertEquals(back.recentWatts.map { it == null }, back.recentHeartRates.map { it == null })
        val gap = back.recentWatts.indexOf(null)..back.recentWatts.lastIndexOf(null)
        assertTrue(back.recentWatts.slice(gap).all { it == null } && gap.count() in 4..6, "one gap, a second at a time: ${back.recentWatts}")
        assertEquals(100, back.recentWatts[gap.first - 1])
        assertEquals(160, back.recentWatts[gap.last + 1], "the average leaves out the empty seconds")
        ride.end()
    }

    @Test
    fun `watts and cadence out of range say so from a step's 10th second on, and heart rate at once`() = runTest(dispatcher) {
        // Under the watts and the cadence of the warm-up and of the block, but for the block's 4th to 6th seconds.
        val script = simulatedRide {
            segment(2.minutes + 3.seconds, watts = 60, cadenceRpm = 50.0, resistance = 20, heartRateBpm = 100)
            segment(3.8.seconds, watts = 180, cadenceRpm = 85.0, resistance = 30, heartRateBpm = 100)
            segment(5.minutes, watts = 250, cadenceRpm = 110.0, resistance = 40, heartRateBpm = 100)
        }
        val ride = startRide(script, endurance)

        val start = frameAfter(ride, 9.seconds + 500.milliseconds)
        assertEquals(9, start.elapsedSeconds)
        assertEquals(null, start.wattsFit)
        assertEquals(null, start.cadenceFit)
        assertEquals(Fit.Under, start.heartRateFit)
        val tenth = frameAfter(ride, 1.seconds)
        assertEquals(Fit.Under, tenth.wattsFit)
        assertEquals(Fit.Under, tenth.cadenceFit)

        assertEquals(Fit.Under, frameAfter(ride, 109.seconds).wattsFit, "the warm-up's last second")
        val blockStart = frameAfter(ride, 1.seconds)
        assertEquals(120, blockStart.elapsedSeconds)
        assertEquals(null, blockStart.wattsFit)
        assertEquals(null, blockStart.cadenceFit)
        val inRange = frameAfter(ride, 6.seconds)
        assertEquals(Fit.In, inRange.wattsFit, "in range shows at once")
        assertEquals(Fit.In, inRange.cadenceFit)
        val ninth = frameAfter(ride, 3.seconds)
        assertEquals(129, ninth.elapsedSeconds)
        assertEquals(null, ninth.wattsFit)
        assertEquals(null, ninth.cadenceFit)
        val over = frameAfter(ride, 1.seconds)
        assertEquals(Fit.Over, over.wattsFit)
        assertEquals(Fit.Over, over.cadenceFit)
        ride.end()
    }

    @Test
    fun `an Intervals ride's frame has no Endurance HR band, and a matched step with no curve no Cadence Band`() = runTest(dispatcher) {
        val ride = startRide(enduranceScript, shortIntervals)

        val frame = frameAfter(ride, 1.minutes)

        assertEquals(null, frame.enduranceHrBand)
        assertEquals(null, frame.heartRateFit)
        assertEquals(null, frame.cadenceBand)
        assertEquals(null, frame.cadenceFit)
        ride.end()
    }

    @Test
    fun `a climb's frame carries its fixed Cadence Band, and the next step goes unnumbered`() = runTest(dispatcher) {
        val hills = RidePlan.Workout(WorkoutFamily.Hills, lengthMinutes = 30, nudgeWatts = 0, shape = WorkoutShape.ShortClimbs)
        val ride = startRide(enduranceScript, hills)

        val frame = frameAfter(ride, 5.minutes + 1.seconds)

        assertEquals(RpmBand(60, 75), frame.cadenceBand)
        assertTrue(frame.step!!.name.startsWith("Climb 1/"), "the step is numbered: ${frame.step}")
        assertEquals("Climb", frame.nextStep?.name)
        ride.end()
    }

    private val shortIntervals =
        RidePlan.Workout(WorkoutFamily.Intervals, lengthMinutes = 30, nudgeWatts = 0, shape = WorkoutShape.ShortIntervals)

    private suspend fun TestScope.startRide(script: SimulatedRide, plan: RidePlan, steadyWatts: Int = 200): RideInProgress {
        val clock = TestClock(testScheduler)
        val rideHub = RideHub(
            { SimulatedTelemetrySource(script, clock) }, clock, TestWallClock(testScheduler), database.rides(), backgroundScope,
            steadyWatts = { steadyWatts },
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

    /** A finished ride of [family] that recorded [samples]. */
    private suspend fun seedRide(family: WorkoutFamily, samples: List<Sample>) {
        val rideId = database.rides().insert(
            Ride(
                startedAt = java.time.Instant.EPOCH,
                timeZone = "UTC",
                mode = RideMode.Workout,
                workoutFamily = family,
                status = RideStatus.Complete,
            ),
        )
        samples.forEach { database.rides().insert(it.copy(rideId = rideId)) }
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
