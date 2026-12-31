package com.spincyclecast.hub.tv

import com.spincyclecast.hub.ride.Direction
import com.spincyclecast.hub.ride.RideInProgress
import com.spincyclecast.hub.ride.SignalState
import com.spincyclecast.hub.ride.cadenceChange
import com.spincyclecast.hub.workout.CadenceBand
import com.spincyclecast.hub.workout.StepKind
import com.spincyclecast.hub.workout.WattBand
import com.spincyclecast.hub.workout.WorkoutStep
import com.spincyclecast.shared.BpmBand
import com.spincyclecast.shared.CurrentStep
import com.spincyclecast.shared.Fit
import com.spincyclecast.shared.HubMessage
import com.spincyclecast.shared.NextStep
import com.spincyclecast.shared.OverlayStep
import com.spincyclecast.shared.RpmBand
import com.spincyclecast.shared.WattRange
import kotlin.math.roundToInt

/**
 * What the Telemetry Overlay shows for [ride] at this moment, worked out here
 * so the TV never disagrees with the Ride Screen. The step is named with
 * [stepName], numbered among the steps of its kind ("Interval 3/6"), and the
 * next one without its number; the Signal Lost bar is worded by [signalBanner].
 *
 * Watts are averaged over the last 3 s and judged against the step's band. The
 * last 30 seconds end in those same watts, so the chart and the number agree.
 * In a matched step, cadence is under or over its Cadence Band only where the
 * cue's rule would cue it for the watts shown, and not judged at all with no
 * band; in other steps it goes by the step's fixed band, though in a warm-up or
 * cool-down it is in band whenever the watts are. For the first
 * [SETTLING_SECONDS] of every step neither says under or over, while the rider
 * is still getting there. The knob is under or over only when the watts are out
 * of band and the knob is on that side of its hint, as the knob cue asks; HR is
 * judged against the Endurance HR band, on Endurance rides only.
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
    val watts = live.watts?.let { soFar.watts ?: it }
    val cue = ride.cue.value?.takeIf { step != null }
    val hint = cue?.knobHint
    val cadenceBand = if (cue?.matched == true) cue.cadenceBand else step?.cadence
    val settling = step != null && elapsed - step.startSecond < SETTLING_SECONDS
    val afterSettling = { fit: Fit? -> fit.takeUnless { settling && it != Fit.In } }
    return HubMessage.OverlayFrame(
        watts = watts,
        wattsFit = step?.let { afterSettling(fit(watts?.toDouble(), it.watts.low, it.watts.high)) },
        // A signal lost or found since the last second changes the watts shown before the next Sample does.
        recentWatts = if (soFar.recentWatts.isEmpty()) emptyList() else soFar.recentWatts.dropLast(1) + watts,
        step = step?.let { CurrentStep(numberedStepName(steps, index, stepName), it.endSecond - elapsed) },
        nextStep = index?.let { steps.getOrNull(it + 1) }?.let { next ->
            NextStep(stepName(next.kind), next.watts.range(), next.lengthSeconds)
        },
        knob = live.resistance,
        knobHint = hint?.knob,
        knobFit = step?.let { knobFit(watts, live.resistance, hint?.knob, it.watts) },
        cadenceRpm = live.cadenceRpm?.roundToInt(),
        cadenceBand = cadenceBand?.let { RpmBand(it.lowRpm, it.highRpm) },
        cadenceFit = step?.let {
            afterSettling(
                if (cue?.matched == true) {
                    matchedCadenceFit(live.cadenceRpm, watts, it.watts, cadenceBand)
                } else {
                    cadenceFit(live.cadenceRpm, watts, it)
                },
            )
        },
        heartRateBpm = live.heartRateBpm,
        heartRateFit = ride.enduranceHrBand?.let { fit(live.heartRateBpm?.toDouble(), it.lowBpm, it.highBpm) },
        recentHeartRates = soFar.recentHeartRates,
        enduranceHrBand = ride.enduranceHrBand?.let { BpmBand(it.lowBpm, it.highBpm) },
        kcal = soFar.kcal,
        elapsedSeconds = elapsed,
        remainingSeconds = steps.lastOrNull()?.let { (it.endSecond - elapsed).coerceAtLeast(0) },
        paused = ride.recorder.paused.value,
        bikeLost = signal.bikeLost,
        heartRateLost = signal.hrStrapLost,
        banner = signalBanner(signal),
    )
}

/** [ride]'s steps for the Watts Guide; none for a Free Ride. */
fun overlaySteps(ride: RideInProgress): List<OverlayStep> =
    ride.steps.map { OverlayStep(it.startSecond, it.endSecond, it.watts.range()) }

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
    return if (step.leavesCadenceAlone(watts)) Fit.In else fit
}

/** Under or over only where the cadence would be cued; nothing with no Cadence Band. */
private fun matchedCadenceFit(cadenceRpm: Double?, watts: Int?, wattBand: WattBand, band: CadenceBand?): Fit? {
    if (cadenceRpm == null || band == null) return null
    return when (cadenceChange(cadenceRpm, band, watts, wattBand, wattsFirst = true)?.direction) {
        Direction.Up -> Fit.Under
        Direction.Down -> Fit.Over
        null -> Fit.In
    }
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

/** How long into a step the watts and cadence are not yet said to be under or over. */
private const val SETTLING_SECONDS = 10
