package com.spincyclecast.hub

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.spincyclecast.hub.history.RideDetail
import com.spincyclecast.hub.history.rideDetail
import com.spincyclecast.hub.queue.QueuedVideo
import com.spincyclecast.hub.ride.RideSummary
import com.spincyclecast.hub.storage.Sample
import com.spincyclecast.hub.storage.WorkoutFamily
import com.spincyclecast.hub.workout.CadenceBand
import com.spincyclecast.hub.workout.StepKind
import com.spincyclecast.hub.workout.WattBand
import com.spincyclecast.hub.workout.WorkoutShape
import com.spincyclecast.hub.workout.WorkoutStep
import com.spincyclecast.hub.workout.completedRide
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

/** The ride detail screen as the rider scrolls and taps it, over rides worked out the way the Ride Hub opens them. */
@RunWith(RobolectricTestRunner::class)
class RideDetailScreenTest {

    @get:Rule
    val compose = createComposeRule()

    /** Monday 30 November 2026. */
    private val monday = LocalDate.parse("2026-11-30")

    private val summary = RideSummary(
        secondsRidden = 2735, kilojoules = 342.0, kilocalories = 340.6, averageWatts = 125.2, peakWatts = 151,
        averageHeartRateBpm = 123.6, maxHeartRateBpm = 131, averageCadenceRpm = 86.4,
        estimatedSeconds = 12, stepSecondsInBand = listOf(470, 2000, 100), wattsAtTargetHr = 131.4,
    )

    private val steps = listOf(
        WorkoutStep(0, 480, StepKind.WarmUp, WattBand(77, 91), CadenceBand(80, 95)),
        WorkoutStep(480, 2400, StepKind.EnduranceBlock, WattBand(119, 131), CadenceBand(80, 95)),
        WorkoutStep(2400, 2735, StepKind.CoolDown, WattBand(77, 91), CadenceBand(80, 95)),
    )

    private val opening = QueuedVideo("opening", "Opening traps", "Chess Club", 1500, live = false, fallbackChannel = false)
    private val endgames = QueuedVideo("endgames", "Rook endgames", "Chess Club", 900, live = false, fallbackChannel = false)
    private val news = QueuedVideo("news", "News 24", "News", 0, live = true, fallbackChannel = true)

    /** A bike that goes quiet for 5 s and a strap that goes quiet for 3 s, in an otherwise steady ride. */
    private val samples = (0 until 120).map { second ->
        Sample(
            rideId = 7, secondOffset = second,
            watts = if (second in 40 until 45) null else 130,
            cadenceRpm = 85.0, resistance = 30,
            heartRateBpm = if (second in 80 until 83) null else 125,
        )
    }

    private val deleted = mutableListOf<Unit>()
    private val backs = mutableListOf<Unit>()

    private val previousEndurance = completedRide(monday.minusDays(2), id = 6, wattsAtTargetHr = 128.0)

    private fun enduranceDetail() = completedRide(monday, id = 7, wattsAtTargetHr = 131.4).let { ride ->
        rideDetail(
            ride.copy(steadyWatts = 125, nudgeWatts = 0, summary = summary), summary, samples, steps,
            listOf(opening, endgames, news), listOf(previousEndurance, ride),
        )
    }

    private fun show(detail: RideDetail) {
        compose.setContent {
            MaterialTheme {
                RideDetailScreen(detail, onBack = { backs += Unit }, onDelete = { deleted += Unit })
            }
        }
    }

    private fun shows(text: String) = compose.onNodeWithText(text).performScrollTo().assertIsDisplayed()

    @Test
    fun `an Endurance ride shows its stats grid, videos and the comparison with the last Endurance ride`() {
        show(enduranceDetail())

        shows("Endurance")
        shows("Mon 30 Nov")
        // The ride's time, and where each chart ends.
        compose.onAllNodesWithText("45:35").assertCountEquals(3)
        shows("342 kJ · 341 kcal")
        shows("125 · 151 W")
        shows("124 · 131 bpm")
        shows("42:50 of 45:35")
        shows("131 W")
        shows("2")
        shows("includes 12 s estimated")
        shows("Watts at Target HR +3 W vs your last Endurance ride (Sat 28 Nov)")
    }

    @Test
    fun `a ride opens with the summary's watts and HR charts, and the gaps in signal are noted`() {
        show(enduranceDetail())

        compose.onNodeWithContentDescription("Watts over the ride, with the step profile").assertIsDisplayed()
        compose.onNodeWithContentDescription("Heart rate over the ride").assertExists()
        compose.onNodeWithContentDescription("Step profile with watts and heart rate").assertDoesNotExist()
        shows("Watts · peak 130 W")
        shows("HR · max 125 bpm")
        shows("Bike Signal Lost for 0:05 in 1 gap, left empty")
        shows("HR Strap Signal Lost for 0:03 in 1 gap, left empty")
    }

    @Test
    fun `a Free Ride has no step blocks, no Watts at Target HR and no comparison`() {
        val freeRide = completedRide(monday, null, id = 8)
        val detail = rideDetail(
            freeRide.copy(summary = summary.copy(stepSecondsInBand = emptyList(), wattsAtTargetHr = null)),
            summary.copy(stepSecondsInBand = emptyList(), wattsAtTargetHr = null), samples.filter { it.secondOffset < 30 }, emptyList(),
            emptyList(), listOf(freeRide),
        )

        show(detail)

        shows("Free Ride")
        compose.onNodeWithContentDescription("Watts over the ride").assertIsDisplayed()
        compose.onNodeWithContentDescription("Heart rate over the ride").assertExists()
        compose.onNodeWithText("Watts at Target HR").assertDoesNotExist()
        compose.onNodeWithText("Time in band").assertDoesNotExist()
        compose.onNodeWithText("Signal Lost", substring = true).assertDoesNotExist()
        compose.onNodeWithText("vs your last", substring = true).assertDoesNotExist()
    }

    private fun showFreeRide(samples: List<Sample>) {
        val ride = completedRide(monday, null, id = 8)
        show(rideDetail(ride, summary.copy(stepSecondsInBand = emptyList()), samples, emptyList(), emptyList(), listOf(ride)))
    }

    @Test
    fun `a ride with no HR readings has no HR chart`() {
        showFreeRide(samples.map { it.copy(heartRateBpm = null) })

        compose.onNodeWithContentDescription("Watts over the ride").assertExists()
        compose.onNodeWithContentDescription("Heart rate over the ride").assertDoesNotExist()
        compose.onNodeWithText("HR Strap Signal Lost", substring = true).assertDoesNotExist()
    }

    @Test
    fun `a Free Ride with no watts has no watts chart`() {
        showFreeRide(samples.map { it.copy(watts = null) })

        compose.onNodeWithContentDescription("Heart rate over the ride").assertExists()
        compose.onNodeWithContentDescription("Watts over the ride").assertDoesNotExist()
        compose.onNodeWithText("Bike Signal Lost", substring = true).assertDoesNotExist()
    }

    @Test
    fun `another family's comparison is average watts and max HR`() {
        val previous = completedRide(monday.minusDays(3), WorkoutFamily.Hills, id = 3)
            .let { it.copy(summary = it.summary!!.copy(averageWatts = 141.6, maxHeartRateBpm = 158)) }
        val ride = completedRide(monday, WorkoutFamily.Hills, id = 4).copy(workoutShape = WorkoutShape.SteadyClimbs, summary = summary)

        show(rideDetail(ride, summary, emptyList(), emptyList(), emptyList(), listOf(previous, ride)))

        shows("Hills · Steady Climbs")
        shows("Avg watts −17 W · Max HR −27 bpm vs your last Hills ride (Fri 27 Nov)")
    }

    @Test
    fun `Back goes back, and deleting a ride asks first`() {
        show(enduranceDetail())

        compose.onNodeWithContentDescription("Back").performClick()
        assertEquals(1, backs.size)

        compose.onNodeWithText("Delete ride").performScrollTo().performClick()
        assertEquals(0, deleted.size, "deleting asks first")
        compose.onNodeWithText("Delete this ride?").assertIsDisplayed()
        compose.onNodeWithText("Delete").performClick()

        assertEquals(1, deleted.size)
    }
}
