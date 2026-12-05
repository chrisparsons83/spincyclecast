package com.spincyclecast.hub.workout

import com.spincyclecast.hub.storage.WorkoutFamily
import java.time.Instant
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class WeeklyPlanTest {

    /** Monday 30 November 2026; the prototype's weeks run from here to Sunday 6 December. */
    private val monday = LocalDate.parse("2026-11-30")

    @Test
    fun `a balanced week asks for two Endurance and two intensity rides whose intensity families rotate`() {
        val enduranceMonday = completedRide(monday)
        val intervalsTuesday = completedRide(monday.plusDays(1), WorkoutFamily.Intervals)
        val enduranceWednesday = completedRide(monday.plusDays(2))
        val hillsThursday = completedRide(monday.plusDays(3), WorkoutFamily.Hills)

        val start = weeklyPlan(emptyList(), monday)
        assertEquals(WorkoutFamily.Intervals, start.suggestedFamily, "the intensity ride comes first while the quotas tie")
        assertEquals(WeekStatus.OnPace, start.status)
        assertEquals(7, start.daysLeft)
        assertEquals(emptyList(), start.ridesThisWeek)

        assertEquals(WorkoutFamily.Intervals, weeklyPlan(listOf(enduranceMonday), monday.plusDays(1)).suggestedFamily)

        val oneOfEach = weeklyPlan(listOf(enduranceMonday, intervalsTuesday), monday.plusDays(2))
        assertEquals(WorkoutFamily.Hills, oneOfEach.suggestedFamily, "after Intervals comes Hills")

        val twoEnduranceOneIntensity = weeklyPlan(listOf(enduranceMonday, intervalsTuesday, enduranceWednesday), monday.plusDays(3))
        assertEquals(WorkoutFamily.Hills, twoEnduranceOneIntensity.suggestedFamily)

        val oneEnduranceTwoIntensity = weeklyPlan(listOf(enduranceMonday, intervalsTuesday, hillsThursday), monday.plusDays(4))
        assertEquals(WorkoutFamily.Endurance, oneEnduranceTwoIntensity.suggestedFamily)

        val done = weeklyPlan(listOf(enduranceMonday, intervalsTuesday, enduranceWednesday, hillsThursday), monday.plusDays(4))
        assertEquals(WeekStatus.Done, done.status)
        assertEquals(WorkoutFamily.Endurance, done.suggestedFamily, "a done week still suggests an easy bonus")
    }

    @Test
    fun `the intensity rotation follows the last intensity ride in history, across weeks`() {
        val lastWeek = monday.minusWeeks(1)
        val history = listOf(
            completedRide(lastWeek, WorkoutFamily.Intervals),
            completedRide(lastWeek.plusDays(2), WorkoutFamily.Hills),
            completedRide(monday),
        )

        assertEquals(WorkoutFamily.Variance, weeklyPlan(history, monday.plusDays(1)).suggestedFamily)
    }

    @Test
    fun `with no intensity ride in history the rotation starts at Intervals`() {
        val history = listOf(completedRide(monday))

        assertEquals(WorkoutFamily.Intervals, weeklyPlan(history, monday.plusDays(1)).suggestedFamily)
    }

    @Test
    fun `this week is Monday to Sunday by the local start date, and lists its rides oldest first`() {
        val sundayBefore = completedRide(monday.minusDays(1))
        // 02:00 UTC is still Sunday evening in Los Angeles, so this ride belongs to the week before.
        val justAfterMidnightUtc = completedRide(monday.minusDays(1), hour = 2).copy(startedAt = Instant.parse("2026-11-30T02:00:00Z"))
        val mondayRide = completedRide(monday)
        val freeRideTuesday = completedRide(monday.plusDays(1), family = null, hour = 8)

        val plan = weeklyPlan(listOf(sundayBefore, justAfterMidnightUtc, freeRideTuesday, mondayRide), monday.plusDays(2))

        assertEquals(
            listOf(WeekRide(monday, WorkoutFamily.Endurance), WeekRide(monday.plusDays(1), null)),
            plan.ridesThisWeek,
        )
    }

    @Test
    fun `the week is on pace while four rides still fit, behind once they cannot, and last day on Sunday with three`() {
        val two = listOf(completedRide(monday), completedRide(monday.plusDays(1), WorkoutFamily.Intervals))

        val thursday = weeklyPlan(two, monday.plusDays(3))
        assertEquals(WeekStatus.OnPace, thursday.status)
        assertEquals(4, thursday.daysLeft)
        assertEquals(6, thursday.possibleRides)
        assertEquals(2, thursday.ridesThisWeek.size)

        val saturday = weeklyPlan(listOf(completedRide(monday)), monday.plusDays(5))
        assertEquals(WeekStatus.Behind, saturday.status)
        assertEquals(2, saturday.daysLeft)
        assertEquals(3, saturday.possibleRides)
        assertEquals(WorkoutFamily.Intervals, saturday.suggestedFamily, "behind still balances the week")

        val sunday = weeklyPlan(two + completedRide(monday.plusDays(2)), monday.plusDays(6))
        assertEquals(WeekStatus.LastDay(weeksInARow = 0), sunday.status)
        assertEquals(1, sunday.daysLeft)
        assertEquals(4, sunday.possibleRides)

        val sundayBehind = weeklyPlan(two, monday.plusDays(6))
        assertEquals(WeekStatus.Behind, sundayBehind.status, "two rides on Sunday cannot make four")
        assertEquals(3, sundayBehind.possibleRides)

        val done = weeklyPlan(fourRidesInWeek(monday), monday.plusDays(4))
        assertEquals(WeekStatus.Done, done.status)
    }

    @Test
    fun `a gap of seven days or more says how long it has been and suggests Endurance`() {
        val history = listOf(completedRide(monday.minusWeeks(1)))

        val gap = weeklyPlan(history, monday)
        assertEquals(WeekStatus.AfterGap(daysSinceLastRide = 7), gap.status)
        assertEquals(WorkoutFamily.Endurance, gap.suggestedFamily)
        assertEquals(emptyList(), gap.ridesThisWeek)

        val sixDays = weeklyPlan(listOf(completedRide(monday.minusDays(6))), monday)
        assertEquals(WeekStatus.OnPace, sixDays.status)

        val noHistory = weeklyPlan(emptyList(), monday)
        assertEquals(WeekStatus.OnPace, noHistory.status)
    }

    @Test
    fun `last day counts completed weeks in a row at four rides before this week`() {
        val history = (1L..3L).flatMap { weeksAgo -> fourRidesInWeek(monday.minusWeeks(weeksAgo)) }
        val thisWeek = listOf(completedRide(monday), completedRide(monday.plusDays(1), WorkoutFamily.Intervals), completedRide(monday.plusDays(2)))

        val plan = weeklyPlan(history + thisWeek, monday.plusDays(6))

        assertEquals(WeekStatus.LastDay(weeksInARow = 3), plan.status)
    }

    @Test
    fun `a week short of four rides breaks the weeks in a row`() {
        val history = fourRidesInWeek(monday.minusWeeks(3)) +
            fourRidesInWeek(monday.minusWeeks(2)) +
            completedRide(monday.minusWeeks(1))
        val thisWeek = listOf(completedRide(monday), completedRide(monday.plusDays(1), WorkoutFamily.Intervals), completedRide(monday.plusDays(2)))

        assertEquals(WeekStatus.LastDay(weeksInARow = 0), weeklyPlan(history + thisWeek, monday.plusDays(6)).status)
    }

    @Test
    fun `Free Rides count toward the four rides but not toward the Endurance and intensity plan`() {
        val freeRideDone = listOf(
            completedRide(monday),
            completedRide(monday.plusDays(1)),
            completedRide(monday.plusDays(2), WorkoutFamily.Intervals),
            completedRide(monday.plusDays(3), family = null),
        )
        assertEquals(WeekStatus.Done, weeklyPlan(freeRideDone, monday.plusDays(4)).status)

        val enduranceAndFree = listOf(completedRide(monday), completedRide(monday.plusDays(1)), completedRide(monday.plusDays(1), family = null))
        assertEquals(WorkoutFamily.Intervals, weeklyPlan(enduranceAndFree, monday.plusDays(2)).suggestedFamily)
    }
}
