package com.spincyclecast.hub

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.AssistChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.spincyclecast.hub.ride.RidePlan
import com.spincyclecast.hub.settings.DefaultLengths
import com.spincyclecast.hub.storage.WorkoutFamily
import com.spincyclecast.hub.workout.MAX_NUDGE_WATTS
import com.spincyclecast.hub.workout.ShapeRotation
import com.spincyclecast.hub.workout.StepKind
import com.spincyclecast.hub.workout.WeekRide
import com.spincyclecast.hub.workout.WeekStatus
import com.spincyclecast.hub.workout.WeeklyPlan
import com.spincyclecast.hub.workout.WorkoutShape
import com.spincyclecast.hub.workout.WorkoutStep
import com.spincyclecast.hub.workout.fitsIn
import com.spincyclecast.hub.workout.shortestLengthMinutes
import com.spincyclecast.hub.workout.NUDGE_STEP_WATTS
import com.spincyclecast.hub.workout.WORKOUT_LENGTHS_MINUTES
import com.spincyclecast.hub.workout.generateWorkout
import java.time.format.TextStyle

/**
 * The pre-ride wizard (portrait). Step 1 picks Free Ride or a Workout Family,
 * with the family that balances the week's 2 Endurance + 2 intensity plan
 * preselected and badged; step 2 picks one of the family's Workout Shapes, the
 * next in [shapeRotation] preselected; step 3 sets the length and nudge. Free
 * Ride and Endurance skip the shape step, and Free Ride, which has no length
 * either, starts at once. Step 4 (videos) arrives with a later ticket.
 */
@Composable
fun WizardScreen(
    steadyWatts: Int,
    defaultLengths: DefaultLengths,
    shapeRotation: ShapeRotation,
    weeklyPlan: WeeklyPlan,
    onStartRide: (RidePlan) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenDebugSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ScreenOrientation(Orientation.Portrait)
    // Null is Free Ride; the weekly plan's family starts selected.
    var family by rememberSaveable { mutableStateOf<WorkoutFamily?>(weeklyPlan.suggestedFamily) }
    var step by rememberSaveable { mutableStateOf(WizardStep.Family) }
    // Null until the rider swaps: the next shape in the family's rotation.
    var chosenShape by rememberSaveable { mutableStateOf<WorkoutShape?>(null) }
    // Null until the rider changes it: the family's default length.
    var lengthMinutes by rememberSaveable { mutableStateOf<Int?>(null) }
    var nudgeWatts by rememberSaveable { mutableIntStateOf(0) }
    Surface(modifier.fillMaxSize()) {
        val chosen = family
        if (chosen == null || step == WizardStep.Family) {
            FamilyStep(
                selected = chosen,
                weeklyPlan = weeklyPlan,
                steadyWatts = steadyWatts,
                defaultLengths = defaultLengths,
                shapeRotation = shapeRotation,
                onSelect = {
                    if (it != family) {
                        chosenShape = null
                        lengthMinutes = null
                    }
                    family = it
                },
                onNext = {
                    when {
                        chosen == null -> onStartRide(RidePlan.FreeRide)
                        WorkoutShape.of(chosen).isEmpty() -> step = WizardStep.LengthAndNudge
                        else -> step = WizardStep.Shape
                    }
                },
                onOpenSettings = onOpenSettings,
                onOpenDebugSettings = onOpenDebugSettings,
            )
        } else {
            val length = lengthMinutes ?: defaultLengths.minutesFor(chosen)
            val nextShape = shapeRotation.next(chosen, length)
            val shape = chosenShape?.takeIf { it.fitsIn(length) } ?: nextShape
            if (step == WizardStep.Shape && shape != null) {
                ShapeStep(
                    family = chosen,
                    selected = shape,
                    nextInRotation = nextShape,
                    steadyWatts = steadyWatts,
                    lengthMinutes = length,
                    onSelect = { chosenShape = it },
                    onBack = { step = WizardStep.Family },
                    onNext = { step = WizardStep.LengthAndNudge },
                )
            } else {
                LengthAndNudgeStep(
                    family = chosen,
                    shape = shape,
                    steadyWatts = steadyWatts,
                    lengthMinutes = length,
                    nudgeWatts = nudgeWatts,
                    onLengthChange = { lengthMinutes = it },
                    onNudgeChange = { nudgeWatts = it },
                    onBack = { step = if (shape == null) WizardStep.Family else WizardStep.Shape },
                    onStart = { minutes -> onStartRide(RidePlan.Workout(chosen, minutes, nudgeWatts, shape)) },
                )
            }
        }
    }
}

private enum class WizardStep { Family, Shape, LengthAndNudge }

/**
 * Step 1: the week's start prompt, then Free Ride and the Workout Families,
 * each with a small step profile: a family with shapes shows the next one in
 * its rotation, at the family's default length, and the weekly plan's family
 * is badged.
 */
@Composable
private fun FamilyStep(
    selected: WorkoutFamily?,
    weeklyPlan: WeeklyPlan,
    steadyWatts: Int,
    defaultLengths: DefaultLengths,
    shapeRotation: ShapeRotation,
    onSelect: (WorkoutFamily?) -> Unit,
    onNext: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenDebugSettings: () -> Unit,
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.choose_a_ride),
                style = MaterialTheme.typography.headlineLarge,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onOpenSettings) { Text(stringResource(R.string.settings)) }
        }
        StartPromptCard(weeklyPlan)
        ChoiceCard(
            title = stringResource(R.string.free_ride),
            description = stringResource(R.string.free_ride_description),
            selected = selected == null,
            onClick = { onSelect(null) },
        ) {
            FreeRideProfile(Modifier.fillMaxWidth().height(40.dp))
        }
        for (family in WorkoutFamily.entries) {
            val length = defaultLengths.minutesFor(family)
            val shape = shapeRotation.next(family, length)
            ChoiceCard(
                title = familyName(family),
                description = stringResource(familyDescription(family)),
                selected = selected == family,
                onClick = { onSelect(family) },
                badge = if (family == weeklyPlan.suggestedFamily) stringResource(R.string.suggested_this_week) else null,
            ) {
                StepProfile(
                    generateWorkout(family, shape, length, steadyWatts, nudgeWatts = 0),
                    nudgedSteadyWatts = steadyWatts,
                    modifier = Modifier.fillMaxWidth().height(40.dp),
                )
            }
        }
        Button(onClick = onNext, modifier = Modifier.fillMaxWidth().height(64.dp)) {
            Text(
                stringResource(if (selected == null) R.string.start_ride else R.string.next),
                style = MaterialTheme.typography.titleLarge,
            )
        }
        TextButton(onClick = onOpenDebugSettings, modifier = Modifier.align(Alignment.CenterHorizontally)) {
            Text(stringResource(R.string.debug_settings))
        }
    }
}

/**
 * Step 1's start prompt: the week's status, the rides done this week and one
 * line of advice, so the suggested family makes sense at a glance.
 */
@Composable
private fun StartPromptCard(plan: WeeklyPlan) {
    val prompt = startPrompt(LocalContext.current, plan)
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(R.string.this_week),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(prompt.headline, style = MaterialTheme.typography.titleMedium)
            if (plan.ridesThisWeek.isNotEmpty()) {
                Text(weekRidesText(plan.ridesThisWeek), style = MaterialTheme.typography.bodyMedium)
            }
            Text(prompt.advice, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** This week's rides as one line, such as "Mon Endurance · Wed Intervals". */
@Composable
private fun weekRidesText(rides: List<WeekRide>): String {
    val labels = mutableListOf<String>()
    val locale = LocalLocale.current.platformLocale
    for (ride in rides) {
        val day = ride.date.dayOfWeek.getDisplayName(TextStyle.SHORT, locale)
        val family = ride.family?.let { familyName(it) } ?: stringResource(R.string.free_ride)
        labels += "$day $family"
    }
    return labels.joinToString(" · ")
}

/** Free Ride's step profile: one flat, uncoloured bar, as it has no steps or targets. */
@Composable
private fun FreeRideProfile(modifier: Modifier = Modifier) {
    val color = MaterialTheme.colorScheme.outlineVariant
    Canvas(modifier) {
        val height = size.height * FREE_RIDE_PROFILE_HEIGHT
        drawRect(color = color, topLeft = Offset(0f, size.height - height), size = Size(size.width, height))
    }
}

private const val FREE_RIDE_PROFILE_HEIGHT = 0.5f

private fun familyDescription(family: WorkoutFamily) = when (family) {
    WorkoutFamily.Endurance -> R.string.endurance_description
    WorkoutFamily.Intervals -> R.string.intervals_description
    WorkoutFamily.Hills -> R.string.hills_description
    WorkoutFamily.Variance -> R.string.variance_description
}

/**
 * Step 2: the family's three shapes as profile cards at the ride's length,
 * coloured by intensity. The next in rotation is badged; a shape too long for
 * the ride is greyed out with the reason and can't be picked.
 */
@Composable
private fun ShapeStep(
    family: WorkoutFamily,
    selected: WorkoutShape,
    nextInRotation: WorkoutShape?,
    steadyWatts: Int,
    lengthMinutes: Int,
    onSelect: (WorkoutShape) -> Unit,
    onBack: () -> Unit,
    onNext: () -> Unit,
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(familyName(family), style = MaterialTheme.typography.headlineLarge)
                Text(stringResource(R.string.choose_a_shape), style = MaterialTheme.typography.titleMedium)
            }
            TextButton(onClick = onBack) { Text(stringResource(R.string.back)) }
        }
        for (shape in WorkoutShape.of(family)) {
            val fits = shape.fitsIn(lengthMinutes)
            if (fits) {
                val steps = generateWorkout(family, shape, lengthMinutes, steadyWatts, nudgeWatts = 0)
                ChoiceCard(
                    title = shapeName(shape),
                    description = repsDescription(steps),
                    selected = shape == selected,
                    onClick = { onSelect(shape) },
                    badge = if (shape == nextInRotation) stringResource(R.string.next_in_rotation) else null,
                ) {
                    StepProfile(steps, nudgedSteadyWatts = steadyWatts, modifier = Modifier.fillMaxWidth().height(56.dp))
                }
            } else {
                ChoiceCard(
                    title = shapeName(shape),
                    description = stringResource(R.string.shape_too_long, shape.shortestLengthMinutes),
                    selected = false,
                    onClick = null,
                )
            }
        }
        Button(onClick = onNext, modifier = Modifier.fillMaxWidth().height(64.dp)) {
            Text(stringResource(R.string.next), style = MaterialTheme.typography.titleLarge)
        }
    }
}

/** A shape's main set as the rider reads it, such as "8 × 1:00 · 2:00 recovery", from its generated [steps]. */
@Composable
private fun repsDescription(steps: List<WorkoutStep>): String {
    val reps = steps.filter { it.kind == StepKind.Recovery }
    val firstRep = steps.dropWhile { it.kind == StepKind.WarmUp }.takeWhile { it.kind != StepKind.Recovery }
    return stringResource(
        R.string.shape_reps,
        reps.size,
        formatDuration(firstRep.sumOf { it.lengthSeconds }),
        formatDuration(reps.first().lengthSeconds),
    )
}

/** A choice card; with no [onClick] it is greyed out and can't be picked. */
@Composable
private fun ChoiceCard(
    title: String,
    description: String,
    selected: Boolean,
    onClick: (() -> Unit)?,
    badge: String? = null,
    profile: @Composable () -> Unit = {},
) {
    OutlinedCard(
        onClick = onClick ?: {},
        enabled = onClick != null,
        border = if (selected) BorderStroke(3.dp, MaterialTheme.colorScheme.primary) else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().alpha(if (onClick == null) DISABLED_ALPHA else 1f),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                if (badge != null) AssistChip(onClick = {}, label = { Text(badge) })
            }
            Text(description, style = MaterialTheme.typography.bodyMedium)
            profile()
        }
    }
}

private const val DISABLED_ALPHA = 0.38f

/**
 * Step 3: a large preview of the Workout, its length and the Steady Watts
 * nudge for this ride. Targets are shown in watts, never percentages.
 */
@Composable
private fun LengthAndNudgeStep(
    family: WorkoutFamily,
    shape: WorkoutShape?,
    steadyWatts: Int,
    lengthMinutes: Int,
    nudgeWatts: Int,
    onLengthChange: (Int) -> Unit,
    onNudgeChange: (Int) -> Unit,
    onBack: () -> Unit,
    onStart: (lengthMinutes: Int) -> Unit,
) {
    // A shape too long for short rides keeps the length where it fits.
    val shortest = shape?.shortestLengthMinutes ?: WORKOUT_LENGTHS_MINUTES.first
    val length = lengthMinutes.coerceIn(shortest, WORKOUT_LENGTHS_MINUTES.last)
    val nudgedSteadyWatts = steadyWatts + nudgeWatts
    val steps = generateWorkout(family, shape, length, steadyWatts, nudgeWatts)
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                workoutName(family, shape),
                style = MaterialTheme.typography.headlineLarge,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onBack) { Text(stringResource(R.string.back)) }
        }
        StepProfile(steps, nudgedSteadyWatts = nudgedSteadyWatts, modifier = Modifier.fillMaxWidth().height(160.dp))
        for (step in steps) {
            Row(Modifier.fillMaxWidth()) {
                Text(stepName(step.kind), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Text(formatDuration(step.lengthSeconds), style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.width(16.dp))
                Text(
                    formatWattBand(step.watts),
                    Modifier.width(110.dp),
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.End,
                )
            }
        }
        Stepper(
            label = stringResource(R.string.length),
            value = stringResource(R.string.minutes, length),
            onDecrease = { onLengthChange(length - WORKOUT_LENGTHS_MINUTES.step) },
            onIncrease = { onLengthChange(length + WORKOUT_LENGTHS_MINUTES.step) },
            canDecrease = length > shortest,
            canIncrease = length < WORKOUT_LENGTHS_MINUTES.last,
        )
        Stepper(
            label = stringResource(R.string.nudge),
            value = if (nudgeWatts == 0) stringResource(R.string.nudge_none) else stringResource(R.string.nudge_watts, nudgeWatts),
            onDecrease = { onNudgeChange(nudgeWatts - NUDGE_STEP_WATTS) },
            onIncrease = { onNudgeChange(nudgeWatts + NUDGE_STEP_WATTS) },
            canDecrease = nudgeWatts > -MAX_NUDGE_WATTS,
            canIncrease = nudgeWatts < MAX_NUDGE_WATTS,
            decreaseLabel = "−$NUDGE_STEP_WATTS W",
            increaseLabel = "+$NUDGE_STEP_WATTS W",
        )
        Text(
            if (nudgeWatts == 0) {
                stringResource(R.string.steady_watts_value, steadyWatts)
            } else {
                stringResource(R.string.steady_watts_nudged, steadyWatts, nudgedSteadyWatts)
            },
            style = MaterialTheme.typography.bodyLarge,
        )
        if (nudgeWatts != 0) {
            Text(
                stringResource(R.string.nudge_this_ride_only),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Button(onClick = { onStart(length) }, modifier = Modifier.fillMaxWidth().height(64.dp)) {
            Text(stringResource(R.string.start_ride), style = MaterialTheme.typography.titleLarge)
        }
    }
}

@Preview(widthDp = 360, heightDp = 720)
@Composable
private fun WizardScreenPreview() {
    MaterialTheme {
        WizardScreen(
            steadyWatts = 140,
            defaultLengths = DefaultLengths(),
            shapeRotation = ShapeRotation(emptyMap()),
            weeklyPlan = WeeklyPlan(
                suggestedFamily = WorkoutFamily.Endurance,
                status = WeekStatus.OnPace,
                ridesThisWeek = emptyList(),
                daysLeft = 7,
                possibleRides = 7,
                runWeeks = 0,
                daysSinceLastRide = null,
            ),
            onStartRide = {},
            onOpenSettings = {},
            onOpenDebugSettings = {},
        )
    }
}
