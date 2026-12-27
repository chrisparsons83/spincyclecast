package com.spincyclecast.hub.tv

import androidx.compose.ui.graphics.toArgb
import com.spincyclecast.design.intensityColor
import com.spincyclecast.hub.ride.RideInProgress
import com.spincyclecast.hub.ride.SignalState
import com.spincyclecast.hub.workout.StepKind
import com.spincyclecast.hub.workout.WattBand
import com.spincyclecast.hub.workout.WorkoutStep
import com.spincyclecast.hub.workout.wattsFirst
import com.spincyclecast.shared.CurrentStep
import com.spincyclecast.shared.Fit
import com.spincyclecast.shared.HubMessage
import com.spincyclecast.shared.NextStep
import com.spincyclecast.shared.OverlayStep
import com.spincyclecast.shared.WattRange
import kotlin.math.roundToInt

/**
 * What the Telemetry Overlay shows for [ride] this second, worked out here so
 * the TV never disagrees with the Ride Screen. Steps are named with
 * [stepName], numbered among the steps of their kind ("Interval 3/6"); the
 * Signal Lost bar is worded by [signalBanner].
 *
 * Watts are averaged over the last 3 s and coloured against the step's band;
 * cadence against its cadence band, though in a warm-up or cool-down it is in
 * band whenever the watts are; the knob under or over only when the watts
 * are out of band and the knob is on that side of its hint, as the knob cue
 * asks; HR against the Endurance HR band on Endurance rides only.
 */
fun overlayFrame(
    ride: RideInProgress,
    stepName: (StepKind) -> String,
    signalBanner: (SignalState) -> String?,
): HubMessage.OverlayFrame {
    val live = ride.recorder.live.value
    val signal = ride.recorder.signal.value
    val elapsed = ride.recorder.secondsRidden.value
    val soFar = ride.soFar.value
    val steps = ride.steps
    val index = ride.stepIndexAt(elapsed)
    val step = index?.let(steps::get)
    val watts = live.watts?.let { soFar.recentWatts ?: it }
    val hint = ride.cue.value?.knobHint?.takeIf { step != null }
    return HubMessage.OverlayFrame(
        watts = watts,
        wattsFit = step?.let { fit(watts?.toDouble(), it.watts.low, it.watts.high) },
        averageWatts = soFar.averageWatts,
        step = step?.let { CurrentStep(numberedStepName(steps, index, stepName), index, it.watts.range(), it.endSecond - elapsed) },
        nextStep = index?.let { steps.getOrNull(it + 1) }?.let { next ->
            NextStep(numberedStepName(steps, index + 1, stepName), next.watts.range(), next.lengthSeconds)
        },
        knob = live.resistance,
        knobHint = hint?.knob,
        knobFit = step?.let { knobFit(watts, live.resistance, hint?.knob, it.watts) },
        cadenceRpm = live.cadenceRpm?.roundToInt(),
        cadenceHintRpm = hint?.cadenceRpm,
        cadenceFit = step?.let { cadenceFit(live.cadenceRpm, watts, it) },
        heartRateBpm = live.heartRateBpm,
        heartRateFit = ride.enduranceHrBand?.let { fit(live.heartRateBpm?.toDouble(), it.lowBpm, it.highBpm) },
        kcal = soFar.kcal,
        elapsedSeconds = elapsed,
        remainingSeconds = steps.lastOrNull()?.let { (it.endSecond - elapsed).coerceAtLeast(0) },
        paused = ride.recorder.paused.value,
        bikeLost = signal.bikeLost,
        heartRateLost = signal.hrStrapLost,
        banner = signalBanner(signal),
    )
}

/**
 * [ride]'s steps for the Step card's mini profile, coloured by intensity as
 * on the Ride Hub's step profiles; none for a Free Ride.
 */
fun overlaySteps(ride: RideInProgress): List<OverlayStep> {
    val steadyWatts = ride.nudgedSteadyWatts ?: return emptyList()
    return ride.steps.map { step ->
        val middle = (step.watts.low + step.watts.high) / 2.0
        OverlayStep(step.startSecond, step.endSecond, step.watts.range(), intensityColor(middle / steadyWatts).toArgb())
    }
}

/** The step at [index] named as the rider reads it, numbered when its kind has more than one step. */
private fun numberedStepName(steps: List<WorkoutStep>, index: Int, stepName: (StepKind) -> String): String {
    val kind = steps[index].kind
    val ofKind = steps.count { it.kind == kind }
    if (ofKind == 1) return stepName(kind)
    val number = steps.take(index + 1).count { it.kind == kind }
    return "${stepName(kind)} $number/$ofKind"
}

private fun fit(value: Double?, low: Int, high: Int): Fit? = when {
    value == null -> null
    value < low -> Fit.Under
    value > high -> Fit.Over
    else -> Fit.In
}

/** A step that asks for watts first leaves the cadence alone while the [watts] shown are in band. */
private fun cadenceFit(cadenceRpm: Double?, watts: Int?, step: WorkoutStep): Fit? {
    val fit = fit(cadenceRpm, step.cadence.lowRpm, step.cadence.highRpm) ?: return null
    return if (step.kind.wattsFirst && watts != null && watts.toDouble() in step.watts) Fit.In else fit
}

private fun knobFit(watts: Int?, knob: Int?, hint: Int?, band: WattBand): Fit? {
    if (watts == null || knob == null || hint == null) return null
    return when {
        watts < band.low && knob < hint -> Fit.Under
        watts > band.high && knob > hint -> Fit.Over
        else -> Fit.In
    }
}

private fun WattBand.range() = WattRange(low, high)
