package com.spincyclecast.hub

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.spincyclecast.hub.history.Calories
import com.spincyclecast.hub.history.Fitness
import com.spincyclecast.hub.history.HISTORY_WEEKS
import com.spincyclecast.hub.history.History
import com.spincyclecast.hub.history.HistoryRide
import com.spincyclecast.hub.history.HistoryWeek
import com.spincyclecast.hub.history.WeekCount
import com.spincyclecast.hub.storage.WorkoutFamily
import com.spincyclecast.hub.workout.RIDES_PER_WEEK
import com.spincyclecast.hub.workout.WeeklyPlan
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

/**
 * History (portrait): one scrolling page that opens with the Start Prompt and
 * a Start ‹family› ride button, then this week's tiles, rides per week,
 * fitness, calories and the most recent rides. Tapping a tile or a ride opens
 * it; Start opens the wizard with the week's family picked.
 */
@Composable
fun HistoryScreen(
    history: History,
    onStartRide: (WorkoutFamily) -> Unit,
    onOpenRide: (rideId: Long) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ScreenOrientation(Orientation.Portrait)
    Surface(modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.history),
                    style = MaterialTheme.typography.headlineLarge,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onBack) { Text(stringResource(R.string.back)) }
            }
            StartPromptSection(history.weeklyPlan, onStartRide)
            ThisWeekSection(history.thisWeek, onOpenRide)
            RidesPerWeekSection(history.ridesPerWeek, history.weeksInARow)
            FitnessSection(history.fitness, history.ridesPerWeek.first().weekStart)
            CaloriesSection(history.calories)
            RidesSection(history.rides, onOpenRide)
        }
    }
}

@Composable
private fun StartPromptSection(plan: WeeklyPlan, onStartRide: (WorkoutFamily) -> Unit) {
    val prompt = startPrompt(LocalContext.current, plan)
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(R.string.this_week),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(prompt.headline, style = MaterialTheme.typography.titleMedium)
            Text(prompt.advice, style = MaterialTheme.typography.bodyMedium)
            Button(
                onClick = { onStartRide(plan.suggestedFamily) },
                modifier = Modifier.fillMaxWidth().height(64.dp),
            ) {
                Text(
                    stringResource(R.string.start_family_ride, familyName(plan.suggestedFamily)),
                    style = MaterialTheme.typography.titleLarge,
                )
            }
        }
    }
}

/** Mon–Sun tiles, each ride a block in its family's colour that opens it, and the week's totals. */
@Composable
private fun ThisWeekSection(week: HistoryWeek, onOpenRide: (Long) -> Unit) {
    val locale = LocalLocale.current.platformLocale
    Section(stringResource(R.string.this_week)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (day in week.days) {
                val dayName = day.date.dayOfWeek.getDisplayName(TextStyle.SHORT, locale)
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(dayName, style = MaterialTheme.typography.labelMedium)
                    val shape = RoundedCornerShape(6.dp)
                    Column(
                        Modifier.fillMaxWidth().height(TILE_HEIGHT).clip(shape)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        for (ride in day.rides) {
                            val label = "$dayName ${rideFamilyName(ride.family)}"
                            Box(
                                Modifier.weight(1f).fillMaxWidth()
                                    .background(familyColor(ride.family))
                                    .clickable { onOpenRide(ride.rideId) }
                                    .semantics { contentDescription = label },
                            )
                        }
                    }
                }
            }
        }
        Text(
            stringResource(R.string.history_week_totals, formatCount(week.kilocalories), week.minutes),
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

/** Weekly bars against a dashed line at four: green when hit, a red stub for none. */
@Composable
private fun RidesPerWeekSection(weeks: List<WeekCount>, weeksInARow: Int) {
    val hit = HIT_GREEN
    val none = MaterialTheme.colorScheme.error
    val some = MaterialTheme.colorScheme.primary
    val goal = MaterialTheme.colorScheme.onSurfaceVariant
    Section(stringResource(R.string.rides_per_week)) {
        Canvas(Modifier.fillMaxWidth().height(CHART_HEIGHT)) {
            val top = maxOf(weeks.maxOf { it.rides }, RIDES_PER_WEEK + 1).toFloat()
            val slot = size.width / weeks.size
            weeks.forEachIndexed { index, week ->
                val height = if (week.rides == 0) EMPTY_BAR_HEIGHT.toPx() else size.height * week.rides / top
                drawRect(
                    color = when {
                        week.hit -> hit
                        week.rides == 0 -> none
                        else -> some
                    },
                    topLeft = Offset(index * slot + slot * BAR_GAP / 2, size.height - height),
                    size = Size(slot * (1 - BAR_GAP), height),
                )
            }
            val goalY = size.height - size.height * RIDES_PER_WEEK / top
            drawLine(
                goal, Offset(0f, goalY), Offset(size.width, goalY), strokeWidth = 2.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 6.dp.toPx())),
            )
        }
        Text(
            pluralStringResource(R.plurals.weeks_in_a_row, weeksInARow, weeksInARow),
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

/**
 * Watts at Target HR per Endurance ride as dots, with Steady Watts as a step
 * line whose dots mark accepted changes, over the weeks from [start].
 */
@Composable
private fun FitnessSection(fitness: Fitness, start: LocalDate) {
    val rideColor = familyColor(WorkoutFamily.Endurance)
    val steadyColor = MaterialTheme.colorScheme.onSurfaceVariant
    val end = start.plusWeeks(HISTORY_WEEKS.toLong())
    val totalDays = ChronoUnit.DAYS.between(start, end).toFloat()
    Section(stringResource(R.string.fitness)) {
        val values = fitness.wattsAtTargetHr.map { it.watts } + fitness.steadyWatts.map { it.watts.toDouble() }
        if (values.isNotEmpty()) {
            Canvas(Modifier.fillMaxWidth().height(CHART_HEIGHT)) {
                val low = values.min() - FITNESS_MARGIN_WATTS
                val high = values.max() + FITNESS_MARGIN_WATTS
                fun x(date: LocalDate) = size.width * ChronoUnit.DAYS.between(start, date) / totalDays
                fun y(watts: Double) = (size.height * (1 - (watts - low) / (high - low))).toFloat()
                val steps = fitness.steadyWatts
                steps.forEachIndexed { index, step ->
                    val from = Offset(x(step.date), y(step.watts.toDouble()))
                    val to = Offset(x(steps.getOrNull(index + 1)?.date ?: end), from.y)
                    drawLine(steadyColor, from, to, strokeWidth = 2.dp.toPx())
                    steps.getOrNull(index + 1)?.let { next ->
                        drawLine(steadyColor, to, Offset(to.x, y(next.watts.toDouble())), strokeWidth = 2.dp.toPx())
                    }
                    if (step.accepted) drawCircle(steadyColor, radius = 4.dp.toPx(), center = from)
                }
                for (point in fitness.wattsAtTargetHr) {
                    drawCircle(rideColor, radius = 4.dp.toPx(), center = Offset(x(point.date), y(point.watts)))
                }
            }
        }
        Text(
            fitness.change?.let { stringResource(R.string.fitness_change, it, HISTORY_WEEKS) }
                ?: stringResource(R.string.fitness_not_enough),
            style = MaterialTheme.typography.bodyLarge,
        )
        fitness.steadyWatts.lastOrNull()?.let {
            Text(
                stringResource(R.string.steady_watts_value, it.watts),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Weekly kcal bars, the completed-week average and this month's total. */
@Composable
private fun CaloriesSection(calories: Calories) {
    val barColor = MaterialTheme.colorScheme.tertiary
    val month = calories.month.month.getDisplayName(TextStyle.FULL_STANDALONE, LocalLocale.current.platformLocale)
    Section(stringResource(R.string.calories)) {
        Canvas(Modifier.fillMaxWidth().height(CHART_HEIGHT)) {
            val weeks = calories.weeklyKilocalories
            val top = maxOf(weeks.maxOf { it.kilocalories }, 1).toFloat()
            val slot = size.width / weeks.size
            weeks.forEachIndexed { index, week ->
                val height = size.height * week.kilocalories / top
                drawRect(
                    color = barColor,
                    topLeft = Offset(index * slot + slot * BAR_GAP / 2, size.height - height),
                    size = Size(slot * (1 - BAR_GAP), height),
                )
            }
        }
        val monthTotal = formatCount(calories.monthKilocalories)
        Text(
            calories.completedWeekAverage
                ?.let { stringResource(R.string.calories_average_and_month, formatCount(it), monthTotal, month) }
                ?: stringResource(R.string.calories_month, monthTotal, month),
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

/** The most recent rides, newest first, with Show all for the rest; each opens the ride. */
@Composable
private fun RidesSection(rides: List<HistoryRide>, onOpenRide: (Long) -> Unit) {
    var showAll by rememberSaveable { mutableStateOf(false) }
    val formatter = DateTimeFormatter.ofPattern("EEE d MMM", LocalLocale.current.platformLocale)
    Section(stringResource(R.string.rides)) {
        if (rides.isEmpty()) {
            Text(stringResource(R.string.no_rides_yet), style = MaterialTheme.typography.bodyMedium)
        }
        for (ride in if (showAll) rides else rides.take(RECENT_RIDES)) {
            val name = ride.family?.let { workoutName(it, ride.shape) } ?: stringResource(R.string.free_ride)
            Row(
                Modifier.fillMaxWidth().clickable { onOpenRide(ride.rideId) }.padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.padding(end = 12.dp).height(32.dp).width(4.dp).background(familyColor(ride.family)))
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.history_ride_title, ride.date.format(formatter), name),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        stringResource(
                            R.string.history_ride_stats,
                            formatDuration(ride.seconds),
                            formatCount(ride.kilocalories.roundToInt()),
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (!showAll && rides.size > RECENT_RIDES) {
            TextButton(onClick = { showAll = true }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.show_all), textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        content()
    }
}

@Composable
private fun rideFamilyName(family: WorkoutFamily?): String =
    family?.let { familyName(it) } ?: stringResource(R.string.free_ride)

/** A whole number with the rider's grouping, such as 1,267. */
@Composable
private fun formatCount(value: Int): String =
    NumberFormat.getIntegerInstance(LocalLocale.current.platformLocale).format(value)

/** How many recent rides show before Show all. */
private const val RECENT_RIDES = 6

private val TILE_HEIGHT = 56.dp
private val CHART_HEIGHT = 120.dp
private val EMPTY_BAR_HEIGHT = 3.dp
private const val BAR_GAP = 0.25f
private const val FITNESS_MARGIN_WATTS = 5.0
private val HIT_GREEN = Color(0xFF3FA34D)
