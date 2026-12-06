package com.spincyclecast.hub

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.spincyclecast.hub.history.history
import com.spincyclecast.hub.storage.SteadyWattsChange
import com.spincyclecast.hub.storage.SteadyWattsChangeReason
import com.spincyclecast.hub.storage.WorkoutFamily
import com.spincyclecast.hub.workout.completedRide
import com.spincyclecast.hub.workout.fourRidesInWeek
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals

/** The History page as the rider scrolls and taps it, over seeded history. */
@RunWith(RobolectricTestRunner::class)
class HistoryScreenTest {

    @get:Rule
    val compose = createComposeRule()

    /** Monday 30 November 2026. */
    private val monday = LocalDate.parse("2026-11-30")
    private val zone = ZoneId.of("America/Los_Angeles")

    private val started = mutableListOf<WorkoutFamily>()
    private val opened = mutableListOf<Long>()

    /** Two full weeks from Monday 9 November, ids 100 to 107 in the order ridden. */
    private val fullWeeks = (3L downTo 2L)
        .flatMap { weeksAgo -> fourRidesInWeek(monday.minusWeeks(weeksAgo)) }
        .mapIndexed { index, ride -> ride.copy(id = 100L + index) }

    private val seeded = fullWeeks +
        listOf(
            completedRide(monday.minusWeeks(1), id = 10, minutes = 60, kcal = 600.0, wattsAtTargetHr = 120.0),
            completedRide(monday, id = 11, minutes = 60, kcal = 610.0, wattsAtTargetHr = 126.0),
            completedRide(monday.plusDays(1), null, id = 12, minutes = 30, kcal = 250.0),
        )

    private val log = listOf(
        SteadyWattsChange(
            changedAt = monday.minusWeeks(20).atStartOfDay(zone).toInstant(), oldWatts = null, newWatts = 125,
            reason = SteadyWattsChangeReason.Initial,
        ),
    )

    private fun showHistory() {
        compose.setContent {
            MaterialTheme {
                HistoryScreen(
                    history = history(seeded, log, monday.plusDays(2), zone),
                    onStartRide = { started += it },
                    onOpenRide = { opened += it },
                    onBack = {},
                )
            }
        }
    }

    private fun shows(text: String) = compose.onNodeWithText(text).performScrollTo().assertIsDisplayed()

    @Test
    fun `the start prompt leads into a ride of the week's family`() {
        showHistory()

        shows("2 of 4 · 5 days left")
        compose.onNodeWithText("Start Variance ride").performScrollTo().performClick()

        assertEquals(listOf(WorkoutFamily.Variance), started)
    }

    @Test
    fun `this week's tiles open their rides, with the week's kcal and minutes`() {
        showHistory()

        shows("860 kcal · 90 min")
        compose.onNodeWithContentDescription("Tue Free Ride").performScrollTo().performClick()

        assertEquals(listOf(12L), opened)
    }

    @Test
    fun `the habit, fitness and calories charts give their numbers`() {
        showHistory()

        shows("0 weeks in a row at 4")
        shows("+6 W Watts at Target HR over 16 weeks")
        shows("Steady Watts 125 W")
        shows("1,267 kcal a week on average · 250 kcal in December")
    }

    @Test
    fun `the six most recent rides are listed, and Show all lists the rest`() {
        showHistory()

        shows("Tue 1 Dec · Free Ride")
        assertEquals(0, compose.onAllNodesWithText("Thu 12 Nov · Hills").fetchSemanticsNodes().size)

        compose.onNodeWithText("Show all").performScrollTo().performClick()
        compose.onNodeWithText("Thu 12 Nov · Hills").performScrollTo().performClick()

        assertEquals(listOf(103L), opened)
    }
}
