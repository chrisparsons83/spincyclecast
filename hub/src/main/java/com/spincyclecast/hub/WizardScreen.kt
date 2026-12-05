package com.spincyclecast.hub

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.spincyclecast.hub.ride.RidePlan
import com.spincyclecast.hub.settings.DefaultLengths
import com.spincyclecast.hub.storage.WorkoutFamily
import com.spincyclecast.hub.workout.MAX_NUDGE_WATTS
import com.spincyclecast.hub.workout.NUDGE_STEP_WATTS
import com.spincyclecast.hub.workout.WORKOUT_LENGTHS_MINUTES
import com.spincyclecast.hub.workout.generateWorkout

/**
 * The pre-ride wizard (portrait). Step 1 picks Free Ride or a Workout Family;
 * Free Ride and Endurance skip the shape step, so Endurance goes on to step 3
 * (length and nudge) and Free Ride, which has neither, starts at once. Other
 * families and step 4 (videos) arrive with later tickets.
 */
@Composable
fun WizardScreen(
    steadyWatts: Int,
    defaultLengths: DefaultLengths,
    onStartRide: (RidePlan) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenDebugSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ScreenOrientation(Orientation.Portrait)
    // Null is Free Ride.
    var family by rememberSaveable { mutableStateOf<WorkoutFamily?>(WorkoutFamily.Endurance) }
    var onLengthStep by rememberSaveable { mutableStateOf(false) }
    // Null until the rider changes it: the family's default length.
    var lengthMinutes by rememberSaveable { mutableStateOf<Int?>(null) }
    var nudgeWatts by rememberSaveable { mutableIntStateOf(0) }
    Surface(modifier.fillMaxSize()) {
        val chosen = family
        if (onLengthStep && chosen != null) {
            LengthAndNudgeStep(
                family = chosen,
                steadyWatts = steadyWatts,
                lengthMinutes = lengthMinutes ?: defaultLengths.minutesFor(chosen),
                nudgeWatts = nudgeWatts,
                onLengthChange = { lengthMinutes = it },
                onNudgeChange = { nudgeWatts = it },
                onBack = { onLengthStep = false },
                onStart = { length -> onStartRide(RidePlan.Workout(chosen, length, nudgeWatts)) },
            )
        } else {
            FamilyStep(
                selected = chosen,
                steadyWatts = steadyWatts,
                defaultLengths = defaultLengths,
                onSelect = { family = it },
                onNext = { if (chosen == null) onStartRide(RidePlan.FreeRide) else onLengthStep = true },
                onOpenSettings = onOpenSettings,
                onOpenDebugSettings = onOpenDebugSettings,
            )
        }
    }
}

/** Step 1: Free Ride and the Workout Families on offer, each with a small step profile. */
@Composable
private fun FamilyStep(
    selected: WorkoutFamily?,
    steadyWatts: Int,
    defaultLengths: DefaultLengths,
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
        FamilyCard(
            title = stringResource(R.string.free_ride),
            description = stringResource(R.string.free_ride_description),
            selected = selected == null,
            onClick = { onSelect(null) },
        )
        FamilyCard(
            title = stringResource(R.string.family_endurance),
            description = stringResource(R.string.endurance_description),
            selected = selected == WorkoutFamily.Endurance,
            onClick = { onSelect(WorkoutFamily.Endurance) },
        ) {
            val length = defaultLengths.minutesFor(WorkoutFamily.Endurance)
            StepProfile(
                generateWorkout(WorkoutFamily.Endurance, length, steadyWatts, nudgeWatts = 0),
                nudgedSteadyWatts = steadyWatts,
                modifier = Modifier.fillMaxWidth().height(40.dp),
            )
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

@Composable
private fun FamilyCard(
    title: String,
    description: String,
    selected: Boolean,
    onClick: () -> Unit,
    profile: @Composable () -> Unit = {},
) {
    OutlinedCard(
        onClick = onClick,
        border = if (selected) BorderStroke(3.dp, MaterialTheme.colorScheme.primary) else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            Text(description, style = MaterialTheme.typography.bodyMedium)
            profile()
        }
    }
}

/**
 * Step 3: a large preview of the Workout, its length and the Steady Watts
 * nudge for this ride. Targets are shown in watts, never percentages.
 */
@Composable
private fun LengthAndNudgeStep(
    family: WorkoutFamily,
    steadyWatts: Int,
    lengthMinutes: Int,
    nudgeWatts: Int,
    onLengthChange: (Int) -> Unit,
    onNudgeChange: (Int) -> Unit,
    onBack: () -> Unit,
    onStart: (lengthMinutes: Int) -> Unit,
) {
    val length = lengthMinutes.coerceIn(WORKOUT_LENGTHS_MINUTES.first, WORKOUT_LENGTHS_MINUTES.last)
    val nudgedSteadyWatts = steadyWatts + nudgeWatts
    val steps = generateWorkout(family, length, steadyWatts, nudgeWatts)
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.family_endurance),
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
            canDecrease = length > WORKOUT_LENGTHS_MINUTES.first,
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
            onStartRide = {},
            onOpenSettings = {},
            onOpenDebugSettings = {},
        )
    }
}
