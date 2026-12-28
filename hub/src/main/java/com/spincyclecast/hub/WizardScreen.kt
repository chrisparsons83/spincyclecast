package com.spincyclecast.hub

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.spincyclecast.design.GlassButton
import com.spincyclecast.design.GlassCard
import com.spincyclecast.design.Palette
import com.spincyclecast.design.withTabularFigures
import com.spincyclecast.hub.debug.TelemetrySourceChoice
import com.spincyclecast.hub.queue.CoverageMeter
import com.spincyclecast.hub.queue.FallbackNotice
import com.spincyclecast.hub.queue.QueuedVideo
import com.spincyclecast.hub.ride.RidePlan
import com.spincyclecast.hub.settings.DefaultLengths
import com.spincyclecast.hub.storage.WatchProgress
import com.spincyclecast.hub.storage.WorkoutFamily
import com.spincyclecast.hub.telemetry.BikeStatus
import com.spincyclecast.hub.telemetry.StrapStatus
import com.spincyclecast.hub.tv.TvStatus
import com.spincyclecast.hub.workout.MAX_NUDGE_WATTS
import com.spincyclecast.hub.workout.NUDGE_STEP_WATTS
import com.spincyclecast.hub.workout.ShapeRotation
import com.spincyclecast.hub.workout.StepKind
import com.spincyclecast.hub.workout.WORKOUT_LENGTHS_MINUTES
import com.spincyclecast.hub.workout.WeekRide
import com.spincyclecast.hub.workout.WeekStatus
import com.spincyclecast.hub.workout.WeeklyPlan
import com.spincyclecast.hub.workout.WorkoutShape
import com.spincyclecast.hub.workout.WorkoutStep
import com.spincyclecast.hub.workout.fitsIn
import com.spincyclecast.hub.workout.generateWorkout
import com.spincyclecast.hub.workout.shortestLengthMinutes
import com.spincyclecast.shared.OverlaySide
import java.time.format.TextStyle

/**
 * The pre-ride wizard (portrait). Step 1 picks Free Ride or a Workout Family,
 * with the family that balances the week's 2 Endurance + 2 intensity plan
 * preselected and badged; step 2 picks one of the family's Workout Shapes, the
 * next in [shapeRotation] preselected; step 3 sets the length and nudge; step
 * 4 shows the Ride Queue against the ride's length and starts the ride. Free
 * Ride and Endurance skip the shape step, and Free Ride, which has no length,
 * goes straight to step 4. "Add or change videos" shows [queueBuilder] in
 * place of the wizard, which keeps its place until the builder is done.
 *
 * The History icon and the Start Prompt on step 1 open History; a [pickedFamily]
 * from History's Start button opens the wizard on the step after step 1 with
 * that family chosen.
 */
@Composable
fun WizardScreen(
    steadyWatts: Int,
    defaultLengths: DefaultLengths,
    shapeRotation: ShapeRotation,
    weeklyPlan: WeeklyPlan,
    queue: List<QueuedVideo>,
    overlaySide: OverlaySide,
    onStartRide: (RidePlan) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenDebugSettings: () -> Unit,
    onOpenHistory: () -> Unit,
    queueBuilder: @Composable (rideLengthSeconds: Int?, onDone: () -> Unit) -> Unit,
    modifier: Modifier = Modifier,
    pickedFamily: WorkoutFamily? = null,
    /** The chosen Telemetry Source; a Sandbox one is warned about on steps 1 and 4. */
    source: TelemetrySourceChoice = TelemetrySourceChoice.Real,
    /** Whether the Telemetry Source is being changed, when no ride can start. */
    switchingSource: Boolean = false,
    /** Chooses the real Telemetry Source, from the Sandbox warning. */
    onUseRealBike: () -> Unit = {},
    /** The bike's connection on the real source; null on a Sandbox source, which needs no bike. */
    bike: BikeStatus? = null,
    /** The HR Strap's connection on the real source, which never gates the start; null on a Sandbox source. */
    strap: StrapStatus? = null,
    onAllowBluetooth: () -> Unit = {},
    /** Whether the one-time bike setup (Auto Connect HR off) is done; it is asked for on the real source until it is. */
    bikeSetupDone: Boolean = true,
    onBikeSetupDone: () -> Unit = {},
    /** Why the Fallback Channel isn't ending the queue, if the rider chose one; null otherwise. */
    fallbackNotice: FallbackNotice? = null,
    /** Every video's Watch Progress by video ID, for step 4's marks and meter. */
    watchProgress: Map<String, WatchProgress> = emptyMap(),
    /** How the TV Companion stands, for step 4's TV chip, as [checkTv] finds it. */
    tvStatus: TvStatus = TvStatus.NotFound,
    /** Whether the TV Companion says it lacks the overlay permission. */
    tvPermissionMissing: Boolean = false,
    /** The pre-ride check of the TV Companion, run while step 4 is on screen and the app in the foreground. */
    checkTv: suspend () -> Unit = {},
) {
    ScreenOrientation(Orientation.Portrait)
    // Null is Free Ride. The family picked in History or tapped on step 1 is selected; until then, the Weekly Plan's.
    var familyPicked by rememberSaveable { mutableStateOf(pickedFamily != null) }
    var pick by rememberSaveable { mutableStateOf(pickedFamily) }
    val family = if (familyPicked) pick else weeklyPlan.suggestedFamily
    var step by rememberSaveable { mutableStateOf(if (pickedFamily == null) WizardStep.Family else pickedFamily.stepAfterFamily()) }
    // Null until the rider swaps: the next shape in the family's rotation.
    var chosenShape by rememberSaveable { mutableStateOf<WorkoutShape?>(null) }
    // Null until the rider changes it: the family's default length.
    var lengthMinutes by rememberSaveable { mutableStateOf<Int?>(null) }
    var nudgeWatts by rememberSaveable { mutableIntStateOf(0) }
    var buildingQueue by rememberSaveable { mutableStateOf(false) }
    val chosen = family
    // A shape too long for short rides keeps the length where it fits.
    val wantedLength = chosen?.let { lengthMinutes ?: defaultLengths.minutesFor(it) }
    val nextShape = if (chosen != null && wantedLength != null) shapeRotation.next(chosen, wantedLength) else null
    val shape = wantedLength?.let { length -> chosenShape?.takeIf { it.fitsIn(length) } } ?: nextShape
    val length = wantedLength?.coerceIn(shape?.shortestLengthMinutes ?: WORKOUT_LENGTHS_MINUTES.first, WORKOUT_LENGTHS_MINUTES.last)
    val plan = if (chosen == null || length == null) RidePlan.FreeRide else RidePlan.Workout(chosen, length, nudgeWatts, shape)
    val rideLengthSeconds = length?.let { it * 60 }
    if (buildingQueue) {
        queueBuilder(rideLengthSeconds) { buildingQueue = false }
        return
    }
    // As coming back from debug settings does: the wizard starts over at step 1,
    // where the bike setup is asked for, keeping nothing picked on the Sandbox.
    val useRealBike = {
        step = WizardStep.Family
        familyPicked = false
        chosenShape = null
        lengthMinutes = null
        nudgeWatts = 0
        onUseRealBike()
    }
    // Its button is also off while a ride is starting, which a change of source would strand.
    val sandboxWarning: @Composable (rideStarting: Boolean) -> Unit = { rideStarting ->
        SandboxSourceCard(source, switching = switchingSource || rideStarting, onUseRealBike = useRealBike)
    }
    Surface(modifier.fillMaxSize(), color = Color.Transparent) {
        when {
            step == WizardStep.Videos -> VideosStep(
                title = if (chosen == null) stringResource(R.string.free_ride) else workoutName(chosen, shape),
                queue = queue,
                fallbackNotice = fallbackNotice,
                watchProgress = watchProgress,
                rideLengthSeconds = rideLengthSeconds,
                overlaySide = overlaySide,
                tvStatus = tvStatus,
                tvPermissionMissing = tvPermissionMissing,
                checkTv = checkTv,
                sandboxWarning = sandboxWarning,
                switchingSource = switchingSource,
                bike = bike,
                strap = strap,
                onAllowBluetooth = onAllowBluetooth,
                onChangeVideos = { buildingQueue = true },
                onBack = { step = if (chosen == null) WizardStep.Family else WizardStep.LengthAndNudge },
                onStart = { onStartRide(plan) },
            )
            chosen == null || length == null || step == WizardStep.Family -> FamilyStep(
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
                    pick = it
                    familyPicked = true
                },
                onNext = { step = chosen.stepAfterFamily() },
                onOpenSettings = onOpenSettings,
                onOpenDebugSettings = onOpenDebugSettings,
                onOpenHistory = onOpenHistory,
                sandboxWarning = { sandboxWarning(false) },
                bike = bike,
                onAllowBluetooth = onAllowBluetooth,
                bikeSetupDone = bikeSetupDone,
                onBikeSetupDone = onBikeSetupDone,
            )
            step == WizardStep.Shape && shape != null -> ShapeStep(
                family = chosen,
                selected = shape,
                nextInRotation = nextShape,
                steadyWatts = steadyWatts,
                lengthMinutes = wantedLength ?: length,
                onSelect = { chosenShape = it },
                onBack = { step = WizardStep.Family },
                onNext = { step = WizardStep.LengthAndNudge },
            )
            else -> LengthAndNudgeStep(
                family = chosen,
                shape = shape,
                steadyWatts = steadyWatts,
                lengthMinutes = length,
                nudgeWatts = nudgeWatts,
                onLengthChange = { lengthMinutes = it },
                onNudgeChange = { nudgeWatts = it },
                onBack = { step = if (shape == null) WizardStep.Family else WizardStep.Shape },
                onNext = { step = WizardStep.Videos },
            )
        }
    }
}

private enum class WizardStep { Family, Shape, LengthAndNudge, Videos }

/** Where Next on step 1 goes with this family chosen; null is Free Ride. */
private fun WorkoutFamily?.stepAfterFamily(): WizardStep = when {
    this == null -> WizardStep.Videos
    WorkoutShape.of(this).isEmpty() -> WizardStep.LengthAndNudge
    else -> WizardStep.Shape
}

/**
 * Step 1: the week's Start Prompt, then Free Ride and the Workout Families,
 * each with a small step profile: a family with shapes shows the next one in
 * its rotation, at the family's default length, and the Weekly Plan's family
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
    onOpenHistory: () -> Unit,
    sandboxWarning: @Composable () -> Unit,
    bike: BikeStatus?,
    onAllowBluetooth: () -> Unit,
    bikeSetupDone: Boolean,
    onBikeSetupDone: () -> Unit,
) {
    ScrollingPage {
        ScreenHeader(stringResource(R.string.choose_a_ride)) {
            HeaderIconButton(R.drawable.ic_history, stringResource(R.string.open_history), onOpenHistory)
            HeaderIconButton(R.drawable.ic_settings, stringResource(R.string.settings), onOpenSettings)
        }
        if (bike != null && !bikeSetupDone) BikeSetupCard(onDone = onBikeSetupDone)
        BikeStatusCard(bike, onAllowBluetooth)
        sandboxWarning()
        StartPromptCard(weeklyPlan, onClick = onOpenHistory)
        ChoiceCard(
            title = stringResource(R.string.free_ride),
            description = stringResource(R.string.free_ride_description),
            selected = selected == null,
            onClick = { onSelect(null) },
        ) {
            FreeRideProfile(Modifier.fillMaxWidth().height(PROFILE_HEIGHT))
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
                    modifier = Modifier.fillMaxWidth().height(PROFILE_HEIGHT),
                )
            }
        }
        PrimaryButton(stringResource(R.string.next), onNext)
        LinkButton(
            stringResource(R.string.debug_settings),
            onClick = onOpenDebugSettings,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
    }
}

/** A step profile on a choice card. */
private val PROFILE_HEIGHT = 32.dp

/** The step profile on step 3, where it is the preview. */
private val PREVIEW_HEIGHT = 112.dp

/**
 * The Start Prompt: the week's status, the rides done this week and one line
 * of advice, so the suggested family makes sense at a glance. On step 1
 * tapping it opens History ([onClick]); at the top of History it carries the
 * Start button as its [action].
 */
@Composable
fun StartPromptCard(
    plan: WeeklyPlan,
    onClick: (() -> Unit)? = null,
    action: @Composable () -> Unit = {},
) {
    val prompt = startPrompt(LocalContext.current, plan)
    val content: @Composable ColumnScope.() -> Unit = {
        Column(Modifier.padding(CARD_PADDING), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                stringResource(R.string.this_week),
                style = MaterialTheme.typography.labelMedium,
                color = Palette.AccentText,
            )
            Text(prompt.headline, style = MaterialTheme.typography.titleMedium)
            if (plan.ridesThisWeek.isNotEmpty()) {
                Text(weekRidesText(plan.ridesThisWeek), style = MaterialTheme.typography.bodyMedium)
            }
            Text(prompt.advice, style = MaterialTheme.typography.bodyMedium, color = Palette.TextSecondary)
            action()
        }
    }
    GlassCard(Modifier.fillMaxWidth(), onClick = onClick, content = content)
}

/** This week's rides as one line, such as "Mon Endurance · Wed Intervals". */
@Composable
private fun weekRidesText(rides: List<WeekRide>): String {
    val labels = mutableListOf<String>()
    val locale = LocalLocale.current.platformLocale
    for (ride in rides) {
        val day = ride.date.dayOfWeek.getDisplayName(TextStyle.SHORT, locale)
        val family = rideFamilyName(ride.family)
        labels += "$day $family"
    }
    return labels.joinToString(" · ")
}

/** Free Ride's step profile: one flat, uncoloured bar, as it has no steps or targets. */
@Composable
private fun FreeRideProfile(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val height = size.height * FREE_RIDE_PROFILE_HEIGHT
        drawRoundRect(
            color = Palette.TextSecondary,
            alpha = FREE_RIDE_PROFILE_ALPHA,
            topLeft = Offset(0f, size.height - height),
            size = Size(size.width, height),
            cornerRadius = CornerRadius(2.dp.toPx()),
        )
    }
}

private const val FREE_RIDE_PROFILE_HEIGHT = 0.5f
private const val FREE_RIDE_PROFILE_ALPHA = 0.35f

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
    ScrollingPage {
        ScreenHeader(familyName(family), subtitle = stringResource(R.string.choose_a_shape), onBack = onBack)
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
                    StepProfile(steps, nudgedSteadyWatts = steadyWatts, modifier = Modifier.fillMaxWidth().height(PROFILE_HEIGHT))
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
        PrimaryButton(stringResource(R.string.next), onNext)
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
    GlassCard(
        onClick = onClick ?: {},
        enabled = onClick != null,
        selected = selected,
        modifier = Modifier.fillMaxWidth().alpha(if (onClick == null) DISABLED_ALPHA else 1f),
    ) {
        Column(Modifier.padding(CARD_PADDING), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                if (badge != null) Badge(badge)
            }
            Text(description, style = MaterialTheme.typography.bodyMedium, color = Palette.TextSecondary)
            profile()
        }
    }
}

/** A small accent pill on a card, such as "Suggested this week". */
@Composable
private fun Badge(text: String) {
    Text(
        text,
        Modifier.border(1.dp, Palette.Accent, CircleShape).padding(horizontal = 10.dp, vertical = 3.dp),
        style = MaterialTheme.typography.labelMedium,
        color = Palette.AccentText,
    )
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
    onNext: () -> Unit,
) {
    val shortest = shape?.shortestLengthMinutes ?: WORKOUT_LENGTHS_MINUTES.first
    val nudgedSteadyWatts = steadyWatts + nudgeWatts
    val steps = generateWorkout(family, shape, lengthMinutes, steadyWatts, nudgeWatts)
    ScrollingPage {
        ScreenHeader(workoutName(family, shape), onBack = onBack)
        SectionCard {
            StepProfile(steps, nudgedSteadyWatts = nudgedSteadyWatts, modifier = Modifier.fillMaxWidth().height(PREVIEW_HEIGHT))
            for (step in steps) {
                Row(Modifier.fillMaxWidth()) {
                    Text(stepName(step.kind), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Text(
                        formatDuration(step.lengthSeconds),
                        style = MaterialTheme.typography.bodyMedium.withTabularFigures(),
                        color = Palette.TextSecondary,
                    )
                    Spacer(Modifier.width(16.dp))
                    Text(
                        formatWattBand(step.watts),
                        Modifier.width(96.dp),
                        style = MaterialTheme.typography.bodyMedium.withTabularFigures(),
                        textAlign = TextAlign.End,
                    )
                }
            }
        }
        SectionCard {
            Stepper(
                label = stringResource(R.string.length),
                value = stringResource(R.string.minutes, lengthMinutes),
                onDecrease = { onLengthChange(lengthMinutes - WORKOUT_LENGTHS_MINUTES.step) },
                onIncrease = { onLengthChange(lengthMinutes + WORKOUT_LENGTHS_MINUTES.step) },
                canDecrease = lengthMinutes > shortest,
                canIncrease = lengthMinutes < WORKOUT_LENGTHS_MINUTES.last,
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
                style = MaterialTheme.typography.bodyMedium,
            )
            if (nudgeWatts != 0) {
                Text(
                    stringResource(R.string.nudge_this_ride_only),
                    style = MaterialTheme.typography.bodySmall,
                    color = Palette.TextSecondary,
                )
            }
        }
        PrimaryButton(stringResource(R.string.next), onNext)
    }
}

/**
 * Step 4: the coverage meter, the queued videos, the TV status and the side
 * the Telemetry Overlay starts on, then Start ride last. A short queue warns
 * but never blocks the start, and neither does the TV. The TV Companion is
 * checked while this step is on screen in the foreground, until Start ride.
 */
@Composable
private fun VideosStep(
    title: String,
    queue: List<QueuedVideo>,
    fallbackNotice: FallbackNotice?,
    watchProgress: Map<String, WatchProgress>,
    rideLengthSeconds: Int?,
    overlaySide: OverlaySide,
    tvStatus: TvStatus,
    tvPermissionMissing: Boolean,
    checkTv: suspend () -> Unit,
    sandboxWarning: @Composable (rideStarting: Boolean) -> Unit,
    switchingSource: Boolean,
    bike: BikeStatus?,
    strap: StrapStatus?,
    onAllowBluetooth: () -> Unit,
    onChangeVideos: () -> Unit,
    onBack: () -> Unit,
    onStart: () -> Unit,
) {
    // The ride looks for the TV on its own once started, so the check stops at Start ride.
    var starting by remember { mutableStateOf(false) }
    if (!starting) {
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        LaunchedEffect(lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { checkTv() } }
    }
    val meter = CoverageMeter(queue, rideLengthSeconds, watchProgress)
    ScrollingPage {
        ScreenHeader(title, subtitle = stringResource(R.string.videos), onBack = onBack)
        SectionCard {
            CoverageMeterView(meter)
            QueueNotices(meter, fallbackNotice)
        }
        SectionCard {
            if (queue.isEmpty()) {
                Text(
                    stringResource(R.string.queue_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Palette.TextSecondary,
                )
            }
            for ((index, video) in queue.withIndex()) {
                Row(
                    Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${index + 1}",
                        Modifier.width(24.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Palette.TextSecondary,
                    )
                    VideoEntry(
                        video.videoId, video.title, video.channelTitle, video.durationSeconds, video.live, Modifier.weight(1f),
                        fallbackChannel = video.fallbackChannel, progress = watchProgress[video.videoId],
                    )
                }
            }
            GlassButton(onClick = onChangeVideos, modifier = Modifier.fillMaxWidth().height(SECONDARY_BUTTON_HEIGHT)) {
                Text(stringResource(R.string.add_or_change_videos))
            }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            TvChip(tvStatus, permissionMissing = tvPermissionMissing)
            if (bike is BikeStatus.Connected) {
                StatusChip(stringResource(R.string.bike_connected), ChipState.Connected)
            }
            if (strap != null) StrapStatusChip(strap)
            StatusChip(stringResource(R.string.overlay_starts_on, overlaySideName(overlaySide)))
        }
        BikeStatusCard(bike, onAllowBluetooth)
        sandboxWarning(starting)
        if (!bike.allowsStart()) {
            Text(
                stringResource(R.string.bike_needed_to_start),
                style = MaterialTheme.typography.bodyMedium,
                color = Palette.LostText,
            )
        }
        // On the real source the bike is required to start a ride. A ride started
        // while the source changes would be stranded on the Ride Hub being replaced.
        PrimaryButton(
            stringResource(R.string.start_ride),
            onClick = {
                starting = true
                onStart()
            },
            enabled = bike.allowsStart() && !switchingSource,
        )
    }
}

@Composable
private fun overlaySideName(side: OverlaySide): String = stringResource(
    when (side) {
        OverlaySide.Left -> R.string.overlay_side_left
        OverlaySide.Right -> R.string.overlay_side_right
        OverlaySide.Top -> R.string.overlay_side_top
        OverlaySide.Bottom -> R.string.overlay_side_bottom
    },
)

@Preview(widthDp = 360, heightDp = 720)
@Composable
private fun WizardScreenPreview() {
    RideHubTheme {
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
            ),
            queue = emptyList(),
            overlaySide = OverlaySide.Right,
            onStartRide = {},
            onOpenSettings = {},
            onOpenDebugSettings = {},
            onOpenHistory = {},
            queueBuilder = { _, _ -> },
        )
    }
}
