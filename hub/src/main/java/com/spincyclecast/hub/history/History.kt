package com.spincyclecast.hub.history

import com.spincyclecast.hub.storage.Ride
import com.spincyclecast.hub.storage.SteadyWattsChange
import com.spincyclecast.hub.storage.SteadyWattsChangeReason
import com.spincyclecast.hub.storage.WorkoutFamily
import com.spincyclecast.hub.workout.DAYS_IN_WEEK
import com.spincyclecast.hub.workout.RIDES_PER_WEEK
import com.spincyclecast.hub.workout.WeeklyPlan
import com.spincyclecast.hub.workout.WorkoutShape
import com.spincyclecast.hub.workout.localDate
import com.spincyclecast.hub.workout.weekStart
import com.spincyclecast.hub.workout.weeklyPlan
import com.spincyclecast.hub.workout.weeksInARow
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlin.math.roundToInt

/** One ride as History lists it; null [family] for a Free Ride. */
data class HistoryRide(
    val rideId: Long,
    val date: LocalDate,
    val family: WorkoutFamily?,
    /** Null for a Free Ride and for Endurance. */
    val shape: WorkoutShape?,
    val seconds: Int,
    val kilocalories: Double,
    /** Null unless an Endurance ride reached it. */
    val wattsAtTargetHr: Double?,
)

/** One day of this week, with its rides in the order they were ridden. */
data class HistoryDay(val date: LocalDate, val rides: List<HistoryRide>)

/** This week, Monday to Sunday, with the week's kcal and minutes so far. */
data class HistoryWeek(val days: List<HistoryDay>, val kilocalories: Int, val minutes: Int)

/**
 * The rides in the week starting [weekStart]; the week is hit at four or more.
 * [beforeFirstRide] marks a week before the rider's first ride in history,
 * which neither the chart nor the calories average counts as missed.
 */
data class WeekCount(val weekStart: LocalDate, val rides: Int, val beforeFirstRide: Boolean = false) {
    val hit: Boolean get() = rides >= RIDES_PER_WEEK
}

/** One Endurance ride's Watts at Target HR, on the day it was ridden. */
data class FitnessPoint(val date: LocalDate, val watts: Double)

/**
 * Steady Watts from [date] until the next step; [accepted] when the rider
 * accepted a suggestion or a gap cut to get here, which the chart marks with
 * a dot.
 */
data class SteadyWattsStep(val date: LocalDate, val watts: Int, val accepted: Boolean)

/** The fitness chart over the [HISTORY_WEEKS] weeks. */
data class Fitness(
    /** Each Endurance ride's Watts at Target HR, oldest first; rides without one are left out. */
    val wattsAtTargetHr: List<FitnessPoint>,
    /** Steady Watts as a step line, from the value in force when the weeks start; empty before it is first set. */
    val steadyWatts: List<SteadyWattsStep>,
    /** The last ride's Watts at Target HR less the first's, in whole watts; null with fewer than two. */
    val change: Int?,
)

/** The kcal ridden in the week starting [weekStart]. */
data class WeekKilocalories(val weekStart: LocalDate, val kilocalories: Int)

/** The calories chart over the [HISTORY_WEEKS] weeks. */
data class Calories(
    /** Oldest first, ending with this week. */
    val weeklyKilocalories: List<WeekKilocalories>,
    /**
     * The average over the completed weeks shown, from the first week with a
     * ride; null until one such week is over.
     */
    val completedWeekAverage: Int?,
    /** This calendar [month]'s kcal so far. */
    val monthKilocalories: Int,
    val month: YearMonth,
)

/** Everything the History page shows, worked out from history; nothing of it is stored. */
data class History(
    /** The week against the Weekly Plan, for the Start Prompt at the top. */
    val weeklyPlan: WeeklyPlan,
    val thisWeek: HistoryWeek,
    /** The last [HISTORY_WEEKS] weeks, oldest first, ending with this week. */
    val ridesPerWeek: List<WeekCount>,
    /** Completed weeks in a row at four rides or more, ending last week; this week counts once it is over. */
    val weeksInARow: Int,
    val fitness: Fitness,
    val calories: Calories,
    /** Every ride, newest first; the page shows the most recent and the rest on Show all. */
    val rides: List<HistoryRide>,
)

/**
 * The History page for [today] from the [completed] rides in history and the
 * Steady Watts change log [steadyWattsChanges]. A ride belongs to the day it
 * started in the time zone it was ridden in; a Steady Watts change to the day
 * it was made in [zone].
 */
fun history(
    completed: List<Ride>,
    steadyWattsChanges: List<SteadyWattsChange>,
    today: LocalDate,
    zone: ZoneId,
): History {
    val rides = completed.sortedBy { it.startedAt }.map { it.toHistoryRide() }
    val weekStart = today.weekStart()
    val firstRideWeek = rides.firstOrNull()?.date?.weekStart()
    val ridesByWeek = rides.groupBy { it.date.weekStart() }
    val weeks = (HISTORY_WEEKS - 1L downTo 0L).map { weekStart.minusWeeks(it) }
    return History(
        weeklyPlan = weeklyPlan(completed, today),
        thisWeek = thisWeek(rides, weekStart),
        ridesPerWeek = weeks.map { week ->
            WeekCount(week, ridesByWeek[week].orEmpty().size, beforeFirstRide = firstRideWeek == null || week < firstRideWeek)
        },
        weeksInARow = weeksInARow(completed, weekStart),
        fitness = fitness(rides, steadyWattsChanges, weeks.first(), zone),
        calories = calories(rides, ridesByWeek, weeks, firstRideWeek, today),
        rides = rides.asReversed(),
    )
}

/**
 * Weekly kcal over [weeks], averaged over the completed ones from the week of
 * the first ride, [firstRideWeek], and this calendar month's kcal for [today].
 */
private fun calories(
    rides: List<HistoryRide>,
    ridesByWeek: Map<LocalDate, List<HistoryRide>>,
    weeks: List<LocalDate>,
    firstRideWeek: LocalDate?,
    today: LocalDate,
): Calories {
    val weekly = weeks.map { week -> WeekKilocalories(week, ridesByWeek[week].orEmpty().sumOf { it.kilocalories }.roundToInt()) }
    val completed = weekly.dropLast(1).filter { firstRideWeek != null && it.weekStart >= firstRideWeek }
    val month = YearMonth.from(today)
    return Calories(
        weeklyKilocalories = weekly,
        completedWeekAverage = completed.takeIf { it.isNotEmpty() }?.map { it.kilocalories }?.average()?.roundToInt(),
        monthKilocalories = rides.filter { YearMonth.from(it.date) == month }.sumOf { it.kilocalories }.roundToInt(),
        month = month,
    )
}

private fun fitness(rides: List<HistoryRide>, changes: List<SteadyWattsChange>, start: LocalDate, zone: ZoneId): Fitness {
    val points = rides
        .filter { it.date >= start && it.family == WorkoutFamily.Endurance }
        .mapNotNull { ride -> ride.wattsAtTargetHr?.let { FitnessPoint(ride.date, it) } }
    val oldestFirst = changes.sortedWith(compareBy({ it.changedAt }, { it.id }))
    val inForceAtStart = oldestFirst.lastOrNull { it.date(zone) < start }
        ?.let { SteadyWattsStep(start, it.newWatts, accepted = false) }
    val steps = listOfNotNull(inForceAtStart) + oldestFirst
        .filter { it.date(zone) >= start }
        .map { SteadyWattsStep(it.date(zone), it.newWatts, accepted = it.reason in ACCEPTED_REASONS) }
    val change = if (points.size < 2) null else (points.last().watts - points.first().watts).roundToInt()
    return Fitness(points, steps, change)
}

private fun SteadyWattsChange.date(zone: ZoneId): LocalDate = changedAt.atZone(zone).toLocalDate()

/** The changes the rider accepted from the Ride Hub, as against setting or editing it by hand. */
private val ACCEPTED_REASONS = setOf(SteadyWattsChangeReason.AcceptedSuggestion, SteadyWattsChangeReason.AcceptedGapCut)

private fun thisWeek(rides: List<HistoryRide>, weekStart: LocalDate): HistoryWeek {
    val days = (0L until DAYS_IN_WEEK.toLong()).map { offset ->
        val date = weekStart.plusDays(offset)
        HistoryDay(date, rides.filter { it.date == date })
    }
    val ridden = days.flatMap { it.rides }
    return HistoryWeek(
        days = days,
        kilocalories = ridden.sumOf { it.kilocalories }.roundToInt(),
        minutes = ridden.sumOf { it.seconds } / SECONDS_PER_MINUTE,
    )
}

private fun Ride.toHistoryRide() = HistoryRide(
    rideId = id,
    date = localDate(),
    family = workoutFamily,
    shape = workoutShape,
    seconds = summary?.secondsRidden ?: actualLengthSeconds ?: 0,
    kilocalories = summary?.kilocalories ?: 0.0,
    wattsAtTargetHr = summary?.wattsAtTargetHr,
)

/** How many weeks History's charts cover, this one included. */
const val HISTORY_WEEKS = 16

private const val SECONDS_PER_MINUTE = 60
