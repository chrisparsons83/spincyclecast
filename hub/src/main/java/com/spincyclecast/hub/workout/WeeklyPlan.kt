package com.spincyclecast.hub.workout

import com.spincyclecast.hub.storage.Ride
import com.spincyclecast.hub.storage.WorkoutFamily
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** How the week stands against the 2 Endurance + 2 intensity plan. */
sealed interface WeekStatus {
    /** Four rides still fit in the days left. */
    data object OnPace : WeekStatus

    /** Four rides no longer fit in the days left. */
    data object Behind : WeekStatus

    /**
     * Sunday, with three rides done: one more makes four, and keeps going
     * [weeksInARow], the completed weeks in a row at four rides or more
     * immediately before this one.
     */
    data class LastDay(val weeksInARow: Int) : WeekStatus

    /** Four rides are done; any more are a bonus. */
    data object Done : WeekStatus

    /** [daysSinceLastRide], seven or more, since the last completed ride of any kind. */
    data class AfterGap(val daysSinceLastRide: Int) : WeekStatus
}

/** One ride done this week, as the wizard lists it; null [family] for a Free Ride. */
data class WeekRide(val date: LocalDate, val family: WorkoutFamily?)

/**
 * The rider's week against the Weekly Plan: [suggestedFamily] keeps the week
 * at 2 Endurance + 2 intensity rides, the intensity rides rotating Intervals →
 * Hills → Variance, and [status] with its counts is what the Start Prompt
 * says. Weeks run Monday–Sunday, and a ride belongs to the week of its local
 * start date in the time zone it was ridden in.
 */
data class WeeklyPlan(
    val suggestedFamily: WorkoutFamily,
    val status: WeekStatus,
    val ridesThisWeek: List<WeekRide>,
    /** Days from today to Sunday, today included. */
    val daysLeft: Int,
    /** Rides possible this week if one is ridden each day left; the goal is always four. */
    val possibleRides: Int,
)

/**
 * Works out the week's plan from the [completed] rides in history and [today]: a pure function
 * of history, so nothing about the week is stored.
 *
 * Until both quotas are met it asks for the family further behind, and the
 * intensity ride when they are equal, so the rotation keeps moving, even when
 * four no longer fit. A done week and a ride after a gap of seven days or more
 * suggest Endurance. The intensity family is the one after the
 * last intensity ride in history, so the rotation carries on across weeks
 * until all three have been ridden.
 */
fun weeklyPlan(completed: List<Ride>, today: LocalDate): WeeklyPlan {
    val weekStart = today.weekStart()
    val thisWeek = completed
        .filter { it.localDate().weekStart() == weekStart }
        .sortedBy { it.startedAt }
    val enduranceRides = thisWeek.count { it.workoutFamily == WorkoutFamily.Endurance }
    val intensityRides = thisWeek.count { it.workoutFamily in INTENSITY_ROTATION }
    val daysLeft = DAYS_IN_WEEK - (today.dayOfWeek.value - 1)
    val possibleRides = thisWeek.size + daysLeft
    val daysSinceLastRide = completed.maxByOrNull { it.startedAt }
        ?.let { ChronoUnit.DAYS.between(it.localDate(), today).toInt() }
    val status = when {
        daysSinceLastRide != null && daysSinceLastRide >= GAP_DAYS -> WeekStatus.AfterGap(daysSinceLastRide)
        thisWeek.size >= RIDES_PER_WEEK -> WeekStatus.Done
        today.dayOfWeek == DayOfWeek.SUNDAY && thisWeek.size == RIDES_PER_WEEK - 1 ->
            WeekStatus.LastDay(weeksInARow(completed, weekStart))
        possibleRides < RIDES_PER_WEEK -> WeekStatus.Behind
        else -> WeekStatus.OnPace
    }
    return WeeklyPlan(
        suggestedFamily = suggestedFamily(status, enduranceRides, intensityRides, completed),
        status = status,
        ridesThisWeek = thisWeek.map { WeekRide(it.localDate(), it.workoutFamily) },
        daysLeft = daysLeft,
        possibleRides = possibleRides,
    )
}

/**
 * The family that balances the week. Endurance is safe after a gap and when the
 * week is done; otherwise it is the family whose quota is further behind, and
 * the intensity ride on a tie.
 */
private fun suggestedFamily(status: WeekStatus, enduranceRides: Int, intensityRides: Int, history: List<Ride>): WorkoutFamily =
    when (status) {
        is WeekStatus.AfterGap, WeekStatus.Done -> WorkoutFamily.Endurance
        WeekStatus.OnPace, WeekStatus.Behind, is WeekStatus.LastDay -> when {
            intensityRides >= INTENSITY_RIDES_PER_WEEK -> WorkoutFamily.Endurance
            enduranceRides >= ENDURANCE_RIDES_PER_WEEK -> nextIntensity(history)
            intensityRides > enduranceRides -> WorkoutFamily.Endurance
            else -> nextIntensity(history)
        }
    }

/** The intensity family after the last intensity ride in [history], or the first ever. */
private fun nextIntensity(history: List<Ride>): WorkoutFamily {
    val last = history.filter { it.workoutFamily in INTENSITY_ROTATION }.maxByOrNull { it.startedAt }
    val next = INTENSITY_ROTATION.indexOf(last?.workoutFamily) + 1
    return INTENSITY_ROTATION[next % INTENSITY_ROTATION.size]
}

/** Completed weeks in a row at four rides or more, ending with the week before [weekStart]. */
fun weeksInARow(completed: List<Ride>, weekStart: LocalDate): Int {
    val ridesByWeek = completed.groupingBy { it.localDate().weekStart() }.eachCount()
    var weeks = 0
    var week = weekStart.minusWeeks(1)
    while ((ridesByWeek[week] ?: 0) >= RIDES_PER_WEEK) {
        weeks++
        week = week.minusWeeks(1)
    }
    return weeks
}

/** The ride's start date in the time zone it was ridden in, which decides its week. */
fun Ride.localDate(): LocalDate = startedAt.atZone(ZoneId.of(timeZone)).toLocalDate()

/** The Monday that starts this date's week. */
fun LocalDate.weekStart(): LocalDate = minusDays((dayOfWeek.value - 1).toLong())

/** The intensity families in rotation order. */
private val INTENSITY_ROTATION = listOf(WorkoutFamily.Intervals, WorkoutFamily.Hills, WorkoutFamily.Variance)

/** Monday to Sunday. */
const val DAYS_IN_WEEK = 7
private const val ENDURANCE_RIDES_PER_WEEK = 2
private const val INTENSITY_RIDES_PER_WEEK = 2

/** The rides a week asks for; a week with this many or more is hit. */
const val RIDES_PER_WEEK = ENDURANCE_RIDES_PER_WEEK + INTENSITY_RIDES_PER_WEEK
private const val GAP_DAYS = 7
