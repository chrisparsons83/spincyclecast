package com.spincyclecast.hub.history

import com.spincyclecast.hub.storage.SteadyWattsChange
import com.spincyclecast.hub.storage.SteadyWattsChangeReason
import com.spincyclecast.hub.storage.WorkoutFamily
import com.spincyclecast.hub.workout.WeekStatus
import com.spincyclecast.hub.workout.completedRide
import com.spincyclecast.hub.workout.fourRidesInWeek
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals

/** The History page's numbers, worked out from stored rides and the Steady Watts log. */
class HistoryTest {

    /** Monday 30 November 2026. */
    private val monday = LocalDate.parse("2026-11-30")
    private val zone = ZoneId.of("America/Los_Angeles")

    @Test
    fun `this week shows a tile per day from Monday with its rides, and the week's kcal and minutes`() {
        val history = listOf(
            completedRide(monday.minusDays(1), id = 1, minutes = 60, kcal = 900.0),
            completedRide(monday, id = 2, minutes = 45, kcal = 410.0),
            completedRide(monday.plusDays(2), WorkoutFamily.Intervals, id = 3, minutes = 40, kcal = 380.0),
            completedRide(monday.plusDays(2), null, id = 4, hour = 18, minutes = 20, kcal = 150.0),
        )

        val week = history(history, emptyList(), monday.plusDays(3), zone).thisWeek

        assertEquals((0L..6L).map { monday.plusDays(it) }, week.days.map { it.date })
        assertEquals(
            listOf(listOf(2L), emptyList(), listOf(3L, 4L), emptyList(), emptyList(), emptyList(), emptyList()),
            week.days.map { day -> day.rides.map { it.rideId } },
        )
        assertEquals(listOf(WorkoutFamily.Intervals, null), week.days[2].rides.map { it.family })
        assertEquals(940, week.kilocalories)
        assertEquals(105, week.minutes)
    }

    @Test
    fun `rides per week is 16 weeks ending with this one, and the run counts only completed weeks at 4`() {
        val history = (1L..3L).flatMap { weeksAgo -> fourRidesInWeek(monday.minusWeeks(weeksAgo)) } +
            listOf(completedRide(monday.minusWeeks(4))) +
            listOf(completedRide(monday.minusWeeks(20))) +
            fourRidesInWeek(monday)

        val result = history(history, emptyList(), monday.plusDays(4), zone)

        assertEquals((15L downTo 0L).map { monday.minusWeeks(it) }, result.ridesPerWeek.map { it.weekStart })
        assertEquals(List(11) { 0 } + listOf(1, 4, 4, 4, 4), result.ridesPerWeek.map { it.rides })
        assertEquals(3, result.weeksInARow)
    }

    @Test
    fun `weeks before the first ride are marked, so they are not shown as missed`() {
        val history = listOf(completedRide(monday.minusWeeks(2)))

        val weeks = history(history, emptyList(), monday, zone).ridesPerWeek

        assertEquals(List(13) { true } + listOf(false, false, false), weeks.map { it.beforeFirstRide })
        assertEquals(listOf(1, 0, 0), weeks.takeLast(3).map { it.rides })
    }

    @Test
    fun `Free Rides count toward the week`() {
        val history = listOf(completedRide(monday, null), completedRide(monday.plusDays(1), null))

        val result = history(history, emptyList(), monday.plusDays(2), zone)

        assertEquals(2, result.ridesPerWeek.last().rides)
    }

    private fun change(date: LocalDate, old: Int?, new: Int, reason: SteadyWattsChangeReason) =
        SteadyWattsChange(changedAt = date.atTime(20, 0).atZone(zone).toInstant(), oldWatts = old, newWatts = new, reason = reason)

    @Test
    fun `fitness plots Watts at Target HR per Endurance ride over the 16 weeks, and the change over them`() {
        val history = listOf(
            completedRide(monday.minusWeeks(16), wattsAtTargetHr = 100.0),
            completedRide(monday.minusWeeks(12), wattsAtTargetHr = 118.4),
            completedRide(monday.minusWeeks(11), WorkoutFamily.Hills),
            completedRide(monday.minusWeeks(8)),
            completedRide(monday.minusWeeks(6), wattsAtTargetHr = 121.0),
            completedRide(monday, wattsAtTargetHr = 126.6),
        )

        val fitness = history(history, emptyList(), monday.plusDays(1), zone).fitness

        assertEquals(
            listOf(
                FitnessPoint(monday.minusWeeks(12), 118.4),
                FitnessPoint(monday.minusWeeks(6), 121.0),
                FitnessPoint(monday, 126.6),
            ),
            fitness.wattsAtTargetHr,
        )
        assertEquals(8, fitness.change)
    }

    @Test
    fun `Steady Watts is a step line from the value in force when the 16 weeks start, marking accepted changes`() {
        val log = listOf(
            change(monday.minusWeeks(2), 130, 124, SteadyWattsChangeReason.AcceptedGapCut),
            change(monday.minusWeeks(5), 125, 130, SteadyWattsChangeReason.ManualEdit),
            change(monday.minusWeeks(10), 120, 125, SteadyWattsChangeReason.AcceptedSuggestion),
            change(monday.minusWeeks(30), null, 120, SteadyWattsChangeReason.Initial),
        )

        val fitness = history(emptyList(), log, monday.plusDays(1), zone).fitness

        assertEquals(
            listOf(
                SteadyWattsStep(monday.minusWeeks(15), 120, accepted = false),
                SteadyWattsStep(monday.minusWeeks(10), 125, accepted = true),
                SteadyWattsStep(monday.minusWeeks(5), 130, accepted = false),
                SteadyWattsStep(monday.minusWeeks(2), 124, accepted = true),
            ),
            fitness.steadyWatts,
        )
        assertEquals(null, fitness.change, "no Endurance rides to compare")
    }

    @Test
    fun `a rider who set Steady Watts within the 16 weeks starts the line there`() {
        val log = listOf(change(monday.minusWeeks(3), null, 140, SteadyWattsChangeReason.Initial))

        val fitness = history(emptyList(), log, monday, zone).fitness

        assertEquals(listOf(SteadyWattsStep(monday.minusWeeks(3), 140, accepted = false)), fitness.steadyWatts)
    }

    @Test
    fun `calories are weekly bars, averaged over completed weeks since the first ride, with this month's total`() {
        val history = listOf(
            completedRide(monday.minusWeeks(2), kcal = 600.0),
            completedRide(monday.minusWeeks(2).plusDays(3), null, kcal = 400.0),
            completedRide(monday, kcal = 300.0),
            completedRide(monday.plusDays(2), WorkoutFamily.Variance, kcal = 250.4),
        )

        val calories = history(history, emptyList(), monday.plusDays(3), zone).calories

        assertEquals(List(13) { 0 } + listOf(1000, 0, 550), calories.weeklyKilocalories.map { it.kilocalories })
        assertEquals(monday, calories.weeklyKilocalories.last().weekStart)
        assertEquals(500, calories.completedWeekAverage, "two completed weeks since the first ride: 1000 and 0")
        assertEquals(250, calories.monthKilocalories, "only Wednesday 2 December is this month")
    }

    @Test
    fun `with no completed week ridden there is no average yet`() {
        val calories = history(listOf(completedRide(monday)), emptyList(), monday.plusDays(1), zone).calories

        assertEquals(null, calories.completedWeekAverage)
    }

    @Test
    fun `rides are listed newest first, Free Rides included`() {
        val history = listOf(
            completedRide(monday.minusWeeks(30), id = 1),
            completedRide(monday, null, id = 3),
            completedRide(monday.minusDays(3), WorkoutFamily.Hills, id = 2),
        )

        val result = history(history, emptyList(), monday.plusDays(1), zone)

        assertEquals(listOf(3L, 2L, 1L), result.rides.map { it.rideId })
        assertEquals(listOf(null, WorkoutFamily.Hills, WorkoutFamily.Endurance), result.rides.map { it.family })
    }

    @Test
    fun `the start prompt is the week's plan`() {
        val result = history(listOf(completedRide(monday)), emptyList(), monday.plusDays(1), zone)

        assertEquals(WorkoutFamily.Intervals, result.weeklyPlan.suggestedFamily)
        assertEquals(WeekStatus.OnPace, result.weeklyPlan.status)
    }
}
