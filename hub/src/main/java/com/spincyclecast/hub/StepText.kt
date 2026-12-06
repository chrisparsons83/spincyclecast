package com.spincyclecast.hub

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.spincyclecast.hub.workout.StepKind
import com.spincyclecast.hub.workout.WattBand

/** A step's name, as the rider sees it. */
@Composable
fun stepName(kind: StepKind): String = stringResource(stepNameRes(kind))

/** A step's name, as the rider sees it, for code outside Compose. */
@StringRes
fun stepNameRes(kind: StepKind): Int = when (kind) {
    StepKind.WarmUp -> R.string.step_warm_up
    StepKind.EnduranceBlock -> R.string.step_endurance
    StepKind.Interval -> R.string.step_interval
    StepKind.Climb -> R.string.step_climb
    StepKind.Under -> R.string.step_under
    StepKind.Over -> R.string.step_over
    StepKind.Recovery -> R.string.step_recovery
    StepKind.SteadyBlock -> R.string.step_steady
    StepKind.CoolDown -> R.string.step_cool_down
}

/** A watt band as the rider reads it: watts, never percentages. */
fun formatWattBand(band: WattBand): String = "${band.low}–${band.high} W"
