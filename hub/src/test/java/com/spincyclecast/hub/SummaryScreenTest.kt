package com.spincyclecast.hub

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import com.spincyclecast.hub.history.rideTraces
import com.spincyclecast.hub.ride.rideSummary
import com.spincyclecast.hub.storage.Ride
import com.spincyclecast.hub.storage.Sample
import com.spincyclecast.hub.storage.WorkoutFamily
import com.spincyclecast.hub.workout.CadenceBand
import com.spincyclecast.hub.workout.StepKind
import com.spincyclecast.hub.workout.WattBand
import com.spincyclecast.hub.workout.WorkoutStep
import com.spincyclecast.hub.workout.completedRide
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

/** The summary's watts and HR charts, over rides worked out from their Samples as the Ride Hub works them out. */
@RunWith(RobolectricTestRunner::class)
class SummaryScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private val monday = LocalDate.parse("2026-11-30")

    /** A 30-minute Workout's steps. */
    private val steps = listOf(
        WorkoutStep(0, 120, StepKind.WarmUp, WattBand(84, 98), CadenceBand(60, 70)),
        WorkoutStep(120, 1680, StepKind.EnduranceBlock, WattBand(133, 147), CadenceBand(80, 95)),
        WorkoutStep(1680, 1800, StepKind.CoolDown, WattBand(84, 98), CadenceBand(60, 70)),
    )

    private val endurance = completedRide(monday, id = 7).copy(hrBandLowBpm = 120, hrBandHighBpm = 130)
    private val freeRide = completedRide(monday, null, id = 8)

    /** Ten minutes of a ride, so a 30-minute Workout ended early. */
    private fun samples(
        watts: (Int) -> Int? = { if (it == 300) 163 else 140 },
        heartRate: (Int) -> Int? = { if (it == 300) 136 else 124 },
    ) = (0 until 600).map { second ->
        Sample(
            rideId = 7, secondOffset = second, watts = watts(second),
            cadenceRpm = 85.0, resistance = 30, heartRateBpm = heartRate(second),
        )
    }

    private fun show(ride: Ride, samples: List<Sample>) {
        val rideSteps = if (ride.workoutFamily == null) emptyList() else steps
        compose.setContent {
            MaterialTheme {
                SummaryScreen(
                    RideHubState.Ended(
                        rideId = ride.id,
                        summary = rideSummary(samples, rideSteps),
                        offersDiscard = false,
                        workoutFamily = ride.workoutFamily,
                        steps = rideSteps,
                        nudgedSteadyWatts = 140.takeIf { ride.workoutFamily != null },
                        traces = rideTraces(ride, samples),
                    ),
                    onAnswerSteadyWattsOffer = {},
                    onDone = {},
                    onDelete = {},
                )
            }
        }
    }

    private fun top(text: String) = compose.onNodeWithText(text).fetchSemanticsNode().positionInRoot.y

    private fun shows(text: String) = compose.onNodeWithText(text).assertExists()

    private fun showsNo(text: String) = compose.onNodeWithText(text, substring = true).assertDoesNotExist()

    @Test
    fun `a Workout's watts and HR charts sit between the stats and the time in band list`() {
        show(endurance, samples())

        val order = listOf("Time", "Watts · peak 163 W", "HR · max 136 bpm", "Time in band", "Done", "Delete ride")
        assertEquals(order, order.sortedBy(::top))
        compose.onAllNodesWithContentDescription("Watts over the ride, with the step profile").assertCountEquals(1)
        compose.onAllNodesWithContentDescription("Heart rate over the ride").assertCountEquals(1)
        showsNo("Signal Lost")
    }

    @Test
    fun `a Workout ended early keeps its Planned Length as the end time on both charts`() {
        show(endurance, samples())

        shows("10:00") // The time ridden, in the stats.
        compose.onAllNodesWithText("0:00").assertCountEquals(2)
        compose.onAllNodesWithText("30:00").assertCountEquals(2)
    }

    @Test
    fun `a Free Ride's charts span the time ridden`() {
        show(freeRide, samples())

        compose.onNodeWithContentDescription("Watts over the ride").assertExists()
        compose.onAllNodesWithText("30:00").assertCountEquals(0)
        // The stats' time and each chart's end.
        compose.onAllNodesWithText("10:00").assertCountEquals(3)
        showsNo("Time in band")
    }

    @Test
    fun `the two charts share one time axis, even when one's labels are wider than the other's`() {
        // A gentle Free Ride: the watts lines are labelled in two digits, the HR lines in three.
        show(freeRide, samples(watts = { 90 }))

        val starts = compose.onAllNodesWithText("0:00").fetchSemanticsNodes().map { it.positionInRoot.x }
        assertEquals(2, starts.size)
        assertEquals(starts.first(), starts.last())
    }

    @Test
    fun `a Free Ride with no readings at all has no charts`() {
        show(freeRide, emptyList())

        shows("Done")
        compose.onNodeWithContentDescription("Watts over the ride").assertDoesNotExist()
        compose.onNodeWithContentDescription("Heart rate over the ride").assertDoesNotExist()
    }

    @Test
    fun `a bike gap is noted with the watts chart and a strap gap with the HR chart`() {
        show(
            endurance,
            samples(
                watts = { if (it in 40 until 45) null else 140 },
                heartRate = { if (it in 80 until 83) null else 124 },
            ),
        )

        val order = listOf(
            "Watts · peak 140 W",
            "Bike Signal Lost for 0:05 in 1 gap, left empty",
            "HR · max 124 bpm",
            "HR Strap Signal Lost for 0:03 in 1 gap, left empty",
            "Time in band",
        )
        assertEquals(order, order.sortedBy(::top))
    }

    @Test
    fun `a ride with no HR readings has no HR chart and no strap gap note`() {
        show(endurance, samples(heartRate = { null }))

        shows("Watts · peak 163 W")
        compose.onNodeWithContentDescription("Heart rate over the ride").assertDoesNotExist()
        showsNo("HR ·")
        showsNo("HR Strap Signal Lost")
    }

    @Test
    fun `a Free Ride the bike never reported on has no watts chart`() {
        show(freeRide, samples(watts = { null }))

        shows("HR · max 136 bpm")
        compose.onNodeWithContentDescription("Watts over the ride").assertDoesNotExist()
        showsNo("Watts ·")
        showsNo("Bike Signal Lost")
    }

    @Test
    fun `a Workout the bike never reported on still shows its step blocks, noted, with no peak`() {
        show(endurance, samples(watts = { null }))

        compose.onNodeWithContentDescription("Watts over the ride, with the step profile").assertExists()
        shows("Watts")
        showsNo("Watts · peak")
        shows("Bike Signal Lost for 10:00 in 1 gap, left empty")
    }

    @Test
    fun `a Workout with no Samples shows its step blocks and no gap note`() {
        show(endurance, emptyList())

        compose.onNodeWithContentDescription("Watts over the ride, with the step profile").assertExists()
        shows("Watts")
        showsNo("Signal Lost")
        compose.onNodeWithContentDescription("Heart rate over the ride").assertDoesNotExist()
    }
}
