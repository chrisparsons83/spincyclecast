package com.spincyclecast.hub.ride

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.spincyclecast.hub.RideHub
import com.spincyclecast.hub.RideHubState
import com.spincyclecast.hub.settings.HrBand
import com.spincyclecast.hub.storage.RideHubDatabase
import com.spincyclecast.hub.storage.SteadyWattsChangeReason
import com.spincyclecast.hub.storage.WorkoutFamily
import com.spincyclecast.hub.telemetry.SimulatedRide
import com.spincyclecast.hub.telemetry.SimulatedTelemetrySource
import com.spincyclecast.hub.telemetry.TestClock
import com.spincyclecast.hub.telemetry.TestWallClock
import com.spincyclecast.hub.telemetry.simulatedRide
import com.spincyclecast.hub.workout.NotEvidence
import com.spincyclecast.hub.workout.SteadyWattsLog
import com.spincyclecast.hub.workout.SteadyWattsOffer
import com.spincyclecast.hub.workout.SteadyWattsOfferAnswer
import com.spincyclecast.hub.workout.SteadyWattsOfferReason
import com.spincyclecast.hub.workout.WorkoutShape
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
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
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

/**
 * Sequences of simulated rides on an in-memory database standing in for the
 * Sandbox, checking after each one
 * whether its summary offers a change to Steady Watts.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class SteadyWattsOfferRideTest {

    private val dispatcher = StandardTestDispatcher()
    private val database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), RideHubDatabase::class.java)
        .setQueryCoroutineContext(dispatcher)
        .build()

    @AfterTest
    fun closeDatabase() = database.close()

    private val endurance = RidePlan.Workout(WorkoutFamily.Endurance, lengthMinutes = 30, nudgeWatts = 0, shape = null)

    /** The rider holds [watts] for [length], with HR in the 120–130 bpm band, or with no strap at all. */
    private fun steady(length: Duration, watts: Int, heartRateBpm: Int? = 125) = simulatedRide {
        segment(length, watts = watts, cadenceRpm = 85.0, resistance = 30, heartRateBpm = heartRateBpm)
    }

    /** A Ride Hub whose next simulated ride is [script], with Steady Watts first set to 125 W. */
    private inner class Rider(scope: TestScope) {
        var script: SimulatedRide = steady(1.minutes, 100)
        private val wallClock = TestWallClock(scope.testScheduler)
        private val clock = TestClock(scope.testScheduler)
        val steadyWatts = SteadyWattsLog(database.steadyWatts(), wallClock)
        val rideHub = RideHub(
            { SimulatedTelemetrySource(script, clock) }, clock, wallClock, database.rides(), scope.backgroundScope,
            steadyWatts = steadyWatts::current,
            changeSteadyWatts = steadyWatts::change,
            hrBand = { HrBand(120, 130) },
        )
    }

    private suspend fun TestScope.rider(): Rider {
        val rider = Rider(this)
        rider.steadyWatts.change(125, SteadyWattsChangeReason.Initial)
        runCurrent()
        return rider
    }

    /**
     * Rides [plan] with [script] for [length] and returns the summary on screen.
     * A Workout ridden to its Planned Length must have ended itself by then, so
     * End ride is pressed only for anything else.
     */
    private suspend fun TestScope.ride(
        rider: Rider,
        script: SimulatedRide,
        plan: RidePlan = endurance,
        length: Duration = 30.minutes,
    ): RideHubState.Ended {
        rider.script = script
        rider.rideHub.startRide(plan, backgroundScope)
        advanceTimeBy(length)
        runCurrent()
        val endsItself = plan is RidePlan.Workout && length >= plan.lengthMinutes.minutes
        if (!endsItself) {
            rider.rideHub.endRide()
            runCurrent()
        }
        return assertIs<RideHubState.Ended>(rider.rideHub.state.value)
    }

    /** Leaves the summary and lets [time] pass before the next ride. */
    private fun TestScope.leave(rider: Rider, time: Duration = 1.days) {
        rider.rideHub.done()
        advanceTimeBy(time)
        runCurrent()
    }

    @Test
    fun `a change is offered only once six qualifying Endurance rides back it, and accepting it logs the change`() =
        runTest(dispatcher) {
            val rider = rider()

            repeat(5) {
                val summary = ride(rider, steady(30.minutes, 133))
                assertEquals(133.0, summary.summary.wattsAtTargetHr)
                assertNull(summary.steadyWattsOffer, "ride ${it + 1}: not yet six qualifying rides")
                assertNull(summary.notEvidence)
                leave(rider)
            }

            // None of these count, or offer anything, and their summaries say why.
            val nudged = ride(rider, steady(30.minutes, 150), plan = endurance.copy(nudgeWatts = 10))
            assertNull(nudged.steadyWattsOffer)
            assertEquals(NotEvidence.Nudged, nudged.notEvidence)
            leave(rider)
            val withoutStrap = ride(rider, steady(30.minutes, 150, heartRateBpm = null))
            assertNull(withoutStrap.steadyWattsOffer)
            assertEquals(NotEvidence.NoHrStrap, withoutStrap.notEvidence)
            leave(rider)
            val freeRide = ride(rider, steady(20.minutes, 150), plan = RidePlan.FreeRide, length = 20.minutes)
            assertNull(freeRide.steadyWattsOffer)
            assertEquals(NotEvidence.FreeRide, freeRide.notEvidence)
            leave(rider)
            val intervals = ride(rider, steady(30.minutes, 150), plan = endurance.copy(family = WorkoutFamily.Intervals, shape = WorkoutShape.ShortIntervals))
            assertNull(intervals.steadyWattsOffer)
            assertEquals(NotEvidence.IntensityFamily, intervals.notEvidence)
            leave(rider)

            val sixth = ride(rider, steady(30.minutes, 133))
            val offer = SteadyWattsOffer(
                fromWatts = 125, toWatts = 135, reason = SteadyWattsOfferReason.Evidence, evidenceWatts = 133.0,
            )
            assertEquals(offer, sixth.steadyWattsOffer)
            assertEquals(offer, database.rides().ride(sixth.rideId)?.steadyWattsOffer, "the offer is saved on the ride")

            rider.rideHub.answerSteadyWattsOffer(SteadyWattsOfferAnswer.Accepted)
            runCurrent()

            val accepted = offer.copy(answer = SteadyWattsOfferAnswer.Accepted)
            assertEquals(accepted, assertIs<RideHubState.Ended>(rider.rideHub.state.value).steadyWattsOffer)
            assertEquals(accepted, database.rides().ride(sixth.rideId)?.steadyWattsOffer)
            assertEquals(135, rider.steadyWatts.current())
            val change = rider.steadyWatts.changes.first().first()
            assertEquals(125, change.oldWatts)
            assertEquals(135, change.newWatts)
            assertEquals(SteadyWattsChangeReason.AcceptedSuggestion, change.reason)
            leave(rider)
            assertEquals(accepted, rider.rideHub.rideDetail(sixth.rideId)?.steadyWattsOffer, "History shows the answer")

            val seventh = ride(rider, steady(30.minutes, 133))
            assertNull(seventh.steadyWattsOffer, "the evidence now matches Steady Watts")
            leave(rider)
        }

    @Test
    fun `14 days after the last ride, a Free Ride included, 5 percent less is offered, and Not now keeps Steady Watts`() =
        runTest(dispatcher) {
            val rider = rider()

            ride(rider, steady(20.minutes, 120), plan = RidePlan.FreeRide, length = 20.minutes)
            leave(rider, 13.days)
            val afterThirteenDays = ride(rider, steady(30.minutes, 120))
            assertNull(afterThirteenDays.steadyWattsOffer)
            leave(rider, 14.days - 6.hours)

            val afterFourteenDays = ride(rider, steady(20.minutes, 120), plan = RidePlan.FreeRide, length = 20.minutes)
            val offer = SteadyWattsOffer(fromWatts = 125, toWatts = 119, reason = SteadyWattsOfferReason.GapCut, daysOff = 14)
            assertEquals(offer, afterFourteenDays.steadyWattsOffer)

            rider.rideHub.answerSteadyWattsOffer(SteadyWattsOfferAnswer.NotNow)
            runCurrent()

            val declined = offer.copy(answer = SteadyWattsOfferAnswer.NotNow)
            assertEquals(declined, assertIs<RideHubState.Ended>(rider.rideHub.state.value).steadyWattsOffer)
            assertEquals(declined, database.rides().ride(afterFourteenDays.rideId)?.steadyWattsOffer)
            assertEquals(125, rider.steadyWatts.current())
            assertEquals(1, rider.steadyWatts.changes.first().size, "only the first entry is logged")
            leave(rider)
        }

    @Test
    fun `an offer left unanswered is not shown when History opens the ride, as it can no longer be answered`() =
        runTest(dispatcher) {
            val rider = rider()

            ride(rider, steady(30.minutes, 120))
            leave(rider, 15.days)
            val unanswered = ride(rider, steady(30.minutes, 120))
            assertEquals(SteadyWattsOfferReason.GapCut, unanswered.steadyWattsOffer?.reason)
            leave(rider)

            val opened = rider.rideHub.rideDetail(unanswered.rideId)
            assertEquals(unanswered.rideId, opened?.rideId)
            assertNull(opened?.steadyWattsOffer)
        }
}
