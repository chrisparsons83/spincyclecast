package com.spincyclecast.hub.ride

import com.spincyclecast.hub.settings.HrBand
import com.spincyclecast.hub.storage.Sample
import com.spincyclecast.hub.storage.WorkoutFamily
import com.spincyclecast.hub.workout.CadenceBand
import com.spincyclecast.hub.workout.StepKind
import com.spincyclecast.hub.workout.WorkoutStep
import kotlin.math.abs
import kotlin.math.roundToInt

/** The step readout and what to change, from the ride's Samples and live numbers. */
data class StepCue(
    val readout: StepReadout,
    /** The cadence this step asks for; cadence is cued before resistance. */
    val cadence: CadenceBand,
    /** The knob that holds this step's band at its cadence; null until the Samples support one. */
    val knobHint: KnobHint?,
    /** Seconds of this step so far whose 3-s smoothed watts were in band. */
    val secondsInBand: Int,
    /** The one thing to change now; null when nothing needs changing. */
    val change: Change?,
)

/** What the rider should change, cadence first and resistance second, unless an Endurance HR cue wins. */
sealed interface Change {
    val direction: Direction

    /** Spin to [targetRpm], the near edge of the step's cadence band. */
    data class Cadence(override val direction: Direction, val targetRpm: Int) : Change

    /** Turn the knob to [target], the hinted knob for this step's band. */
    data class Knob(override val direction: Direction, val target: Int) : Change

    /**
     * An Endurance HR cue: change power by [wattsDelta], with the knob step when
     * the rider's own table can translate it. HR wins over the watt band.
     */
    data class HeartRate(override val direction: Direction, val wattsDelta: Int, val knobSteps: Int?) : Change
}

enum class Direction { Up, Down }

/**
 * The Cue engine: works out the step readout and the one cue to show from the
 * ride's Samples and live numbers.
 *
 * Cadence comes first, then the knob, so the rider fixes the easier thing
 * first. On an Endurance ride the HR band wins: once the rider is past the
 * warm-up and three minutes more, a smoothed HR outside the band's own cue
 * band asks for an HR-sized change, and while HR is out no watt-band cue is
 * shown, so the app never cues up against drift.
 */
class CueEngine(
    private val steps: List<WorkoutStep>,
    /** The Workout Family, for HR cues; null for a Free Ride. */
    private val family: WorkoutFamily?,
    private val hrBand: HrBand,
    private val knobHints: KnobHintTable,
) {

    /**
     * The cue after [secondsRidden] seconds of riding: the step that second
     * falls in. Null for a Free Ride or once the Workout's steps are all done.
     */
    fun cue(samples: List<Sample>, live: LiveNumbers, secondsRidden: Int): StepCue? {
        val step = steps.firstOrNull { secondsRidden >= it.startSecond && secondsRidden < it.endSecond } ?: return null
        val knobHint = knobHints.hint(step.watts, step.cadence)
        return StepCue(
            readout = StepReadout(step.kind, step.watts, step.endSecond - secondsRidden),
            cadence = step.cadence,
            knobHint = knobHint,
            secondsInBand = secondsInBand(step, samples),
            change = change(samples, live, step, secondsRidden, knobHint),
        )
    }

    private fun change(samples: List<Sample>, live: LiveNumbers, step: WorkoutStep, secondsRidden: Int, knobHint: KnobHint?): Change? {
        heartRateChange(samples, step, secondsRidden)?.let { return it }
        val smoothed = if (hrCueWindow(step, secondsRidden)) smoothedHr(samples, secondsRidden - 1) else null
        // While HR is out of its cue band it owns the target: no watt-band cue
        // may tell the rider to push, however far under the band the watts are.
        if (smoothed?.let(::hrDirection) != null) return null
        val change = stepChange(live, step, knobHint)
        // Once HR drives the block, the watt band never asks for more: after an
        // HR cue eased the rider off, a knob-up would cue them back up against drift.
        return change.takeUnless { smoothed != null && it is Change.Knob && it.direction == Direction.Up }
    }

    /** The cadence cue first; once cadence is in band, the knob cue when the watts are out of band. */
    private fun stepChange(live: LiveNumbers, step: WorkoutStep, knobHint: KnobHint?): Change? {
        val cadence = live.cadenceRpm
        if (cadence != null) {
            if (cadence < step.cadence.lowRpm) return Change.Cadence(Direction.Up, step.cadence.lowRpm)
            if (cadence > step.cadence.highRpm) return Change.Cadence(Direction.Down, step.cadence.highRpm)
        }
        val watts = live.watts ?: return null
        if (watts.toDouble() in step.watts) return null
        val hint = knobHint ?: return null
        val knob = live.resistance ?: return null
        return when {
            watts < step.watts.low && knob < hint.knob -> Change.Knob(Direction.Up, hint.knob)
            watts > step.watts.high && knob > hint.knob -> Change.Knob(Direction.Down, hint.knob)
            else -> null
        }
    }

    /**
     * The HR cue to show, or null. Replaying the cue window from its start makes
     * this a pure function of the Samples: one cue, up briefly, then no new one
     * for [HR_CUE_LOCKOUT_SECONDS].
     */
    private fun heartRateChange(samples: List<Sample>, step: WorkoutStep, secondsRidden: Int): Change.HeartRate? {
        if (!hrCueWindow(step, secondsRidden)) return null
        val bySecond = samples.associateBy { it.secondOffset }
        val lastRecorded = secondsRidden - 1
        var lastCueSecond: Int? = null
        var cue: Change.HeartRate? = null
        for (second in step.startSecond + HR_SETTLE_SECONDS until secondsRidden) {
            val direction = smoothedHr(bySecond, second)?.let(::hrDirection)
            if (direction == null) {
                // Back in the band: the cue is done, though the lockout still counts from the last one.
                cue = null
                continue
            }
            if (lastCueSecond == null || second - lastCueSecond >= HR_CUE_LOCKOUT_SECONDS) {
                lastCueSecond = second
                cue = heartRateCue(direction, bySecond[second])
            } else if (cue != null && cue.direction != direction) {
                // HR crossed to the other side inside the lockout: keep the cue honest.
                cue = heartRateCue(direction, bySecond[second])
            }
        }
        val fired = lastCueSecond ?: return null
        return cue?.takeIf { lastRecorded - fired < HR_CUE_VISIBLE_SECONDS }
    }

    /** One HR cue: the watts to change and, when the rider's table can, the knob step that is worth. */
    private fun heartRateCue(direction: Direction, sample: Sample?): Change.HeartRate {
        val watts = sample?.watts
        val cadence = sample?.cadenceRpm
        // Ask for the knob the target watts needs at this cadence, relative to
        // the knob the rider's own watts need: a table of their own, not a guess.
        val knobSteps = if (watts != null && cadence != null) {
            val target = if (direction == Direction.Up) watts + HR_CUE_WATTS else watts - HR_CUE_WATTS
            val from = knobHints.knobFor(watts.toDouble(), cadence)
            val to = knobHints.knobFor(target.toDouble(), cadence)
            if (from != null && to != null && from != to) abs(to - from) else null
        } else {
            null
        }
        return Change.HeartRate(direction, HR_CUE_WATTS, knobSteps)
    }

    /** HR cues belong to an Endurance block, from 3 minutes after the warm-up. */
    private fun hrCueWindow(step: WorkoutStep, secondsRidden: Int): Boolean =
        family == WorkoutFamily.Endurance && step.kind == StepKind.EnduranceBlock &&
            secondsRidden >= step.startSecond + HR_SETTLE_SECONDS

    private fun hrDirection(hr: Int): Direction? = when {
        hr > cueHighBpm -> Direction.Down
        hr < cueLowBpm -> Direction.Up
        else -> null
    }

    /** HR averaged over the last [HR_SMOOTHING_SECONDS]; null until enough of them are present. */
    private fun smoothedHr(samples: List<Sample>, second: Int): Int? = smoothedHr(samples.associateBy { it.secondOffset }, second)

    private fun smoothedHr(bySecond: Map<Int, Sample>, second: Int): Int? {
        val window = (second - HR_SMOOTHING_SECONDS + 1..second).mapNotNull { bySecond[it]?.heartRateBpm }
        return if (window.size >= HR_SMOOTHING_MIN_SAMPLES) window.average().roundToInt() else null
    }

    /** The band the cue holds to: just inside the rider's Endurance HR band, 121–129 for the default. */
    private val cueLowBpm = if (hrBand.highBpm - hrBand.lowBpm >= 2) hrBand.lowBpm + 1 else hrBand.lowBpm
    private val cueHighBpm = if (hrBand.highBpm - hrBand.lowBpm >= 2) hrBand.highBpm - 1 else hrBand.highBpm
}

/** HR is averaged over about 10 s before it cues, so a single Sample never triggers one. */
private const val HR_SMOOTHING_SECONDS = 10
private const val HR_SMOOTHING_MIN_SAMPLES = 5

/** No HR cues during the warm-up or for 3 minutes after it. */
private const val HR_SETTLE_SECONDS = 3 * 60

/** Each HR cue asks for about 10–15 W, roughly 4–6 bpm at the rider's HR gain. */
private const val HR_CUE_WATTS = 15

/** At least this long between HR cues, so the rider is not chased by HR's lag. */
private const val HR_CUE_LOCKOUT_SECONDS = 90

/** How long a cue stays on screen; long enough to read while riding, short enough not to nag. */
private const val HR_CUE_VISIBLE_SECONDS = 15
