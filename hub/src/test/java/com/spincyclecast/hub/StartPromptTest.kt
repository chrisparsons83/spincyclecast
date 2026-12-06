package com.spincyclecast.hub

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.spincyclecast.hub.storage.WorkoutFamily
import com.spincyclecast.hub.workout.completedRide
import com.spincyclecast.hub.workout.fourRidesInWeek
import com.spincyclecast.hub.workout.weeklyPlan
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

/** The five wordings of the Start Prompt on wizard step 1. */
@RunWith(RobolectricTestRunner::class)
class StartPromptTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    /** Monday 30 November 2026. */
    private val monday = LocalDate.parse("2026-11-30")

    @Test
    fun `on pace names the family that keeps the week balanced`() {
        val history = listOf(completedRide(monday), completedRide(monday.plusDays(1)), completedRide(monday.plusDays(2), WorkoutFamily.Intervals))

        val prompt = startPrompt(context, weeklyPlan(history, monday.plusDays(3)))

        assertEquals("3 of 4 · 4 days left", prompt.headline)
        assertEquals("On pace. Hills is next: 2 Endurance + 2 intensity.", prompt.advice)
    }

    @Test
    fun `behind says how many more rides are possible and names the family that keeps the week balanced`() {
        val history = listOf(completedRide(monday))

        val prompt = startPrompt(context, weeklyPlan(history, monday.plusDays(5)))

        assertEquals("1 of 4 · 2 days left", prompt.headline)
        assertEquals("4 is out of reach this week; 2 more makes 3. Intervals today keeps the habit.", prompt.advice)
    }

    @Test
    fun `last day asks for the fourth ride and the run it keeps going`() {
        val history = (1L..3L).flatMap { weeksAgo -> fourRidesInWeek(monday.minusWeeks(weeksAgo)) } +
            listOf(completedRide(monday), completedRide(monday.plusDays(1)), completedRide(monday.plusDays(2)))

        val prompt = startPrompt(context, weeklyPlan(history, monday.plusDays(6)))

        assertEquals("3 of 4 · last day", prompt.headline)
        assertEquals("Ride today to make 4 and keep the 3-week run going.", prompt.advice)
    }

    @Test
    fun `last day with no run asks only for the fourth ride`() {
        val history = listOf(completedRide(monday), completedRide(monday.plusDays(1)), completedRide(monday.plusDays(2)))

        val prompt = startPrompt(context, weeklyPlan(history, monday.plusDays(6)))

        assertEquals("3 of 4 · last day", prompt.headline)
        assertEquals("Ride today to make 4 and finish the week.", prompt.advice)
    }

    @Test
    fun `done celebrates the week and suggests an easy bonus`() {
        val prompt = startPrompt(context, weeklyPlan(fourRidesInWeek(monday), monday.plusDays(4)))

        assertEquals("4 of 4 · week done", prompt.headline)
        assertEquals("Week hit. Extra rides still count; an easy Endurance ride is a good bonus.", prompt.advice)
    }

    @Test
    fun `after a gap of seven days or more it welcomes the rider back to Endurance`() {
        val history = listOf(completedRide(monday.minusDays(7)))

        val prompt = startPrompt(context, weeklyPlan(history, monday.plusDays(2)))

        assertEquals("9 days since your last ride", prompt.headline)
        assertEquals("Welcome back. Start with Endurance to ease back in.", prompt.advice)
    }
}
