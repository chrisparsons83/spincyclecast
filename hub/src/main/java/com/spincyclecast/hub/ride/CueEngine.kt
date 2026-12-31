package com.spincyclecast.hub.ride

import com.spincyclecast.hub.settings.HrBand
import com.spincyclecast.hub.storage.Sample
import com.spincyclecast.hub.storage.WorkoutFamily
import com.spincyclecast.hub.workout.CadenceBand
import com.spincyclecast.hub.workout.StepKind
import com.spincyclecast.hub.workout.WattBand
import com.spincyclecast.hub.workout.WorkoutStep
import kotlin.math.abs
import kotlin.math.roundToInt

/** The step readout and what to change, from the ride's Samples and live numbers. */
data class StepCue(
    val readout: StepReadout,
    /** The knob that holds this step's band at its cadence; null until the Samples support one, and in a matched step. */
    val knobHint: KnobHint?,
    /** Seconds of this step so far whose 3-s smoothed watts were in band. */
    val secondsInBand: Int,
    /** The one thing to change now; null when nothing needs changing. */
    val change: Change?,
    /**
     * Whether the step is matched: its Cadence Band is what makes its watts at
     * the rider's knob, rather than the family's fixed one.
     */
    val matched: Boolean = false,
    /**
     * A matched step's Cadence Band at the knob now; null with no knob value or
     * no curve that reaches, and in other steps.
     */
    val cadenceBand: CadenceBand? = null,
)

/** What the rider should change, cadence or resistance, unless an Endurance HR cue wins. */
sealed interface Change {
    val direction: Direction

    /** Spin to [targetRpm], the near edge of the step's Cadence Band. */
    data class Cadence(override val direction: Direction, val targetRpm: Int) : Change

    /** Turn the knob to [target], the hinted knob for this step's band. */
    data class Knob(override val direction: Direction, val target: Int) : Change

    /**
     * An Endurance HR cue: change power by [wattsDelta], with the knob step when
     * the rider's own table can translate it. HR wins over the watt band.
     */
    data class HeartRate(override val direction: Direction, val wattsDelta: Int, val knobSteps: Int?) : Change
}

/** Which way to change; [sign] is +1 for more, -1 for less. */
enum class Direction(val sign: Int) { Up(1), Down(-1) }

/**
 * The Cue engine: works out the step readout and the one cue to show from the
 * ride's Samples and live numbers.
 *
 * In a matched step (every step of Intervals and Variance, and of Hills but
 * the climbs) the rider leaves the knob alone and the Cadence Band comes from
 * their own curve at that knob. Nothing is cued while the 3 s average watts,
 * which the Telemetry Overlay shows, are in band;
 * out of band, the cadence is cued only when coming back into the Cadence Band
 * would bring them back. The knob is never hinted or cued.
 *
 * In other steps cadence comes first, then the knob, so the rider fixes the
 * easier thing first. A warm-up or cool-down follows watts first instead:
 * nothing is cued while they are in band, and a cadence cue that would push
 * them further out gives way to the knob.
 *
 * On an Endurance ride the HR band wins: from minute 10 of the ride, a
 * smoothed HR outside the band's own cue band asks for an HR-sized change, and
 * from then on, while the HR Strap gives a smoothed HR, no knob cue is shown
 * either way, so the app never cues up against drift. Cadence is the family's
 * feel, not its intensity, so it is still cued.
 */
class CueEngine(
    private val steps: List<WorkoutStep>,
    /** The Workout Family, for HR cues; null for a Free Ride. */
    private val family: WorkoutFamily?,
    private val hrBand: HrBand,
    private val knobHints: KnobHintTable,
    private val cadenceCurves: CadenceCurves = CadenceCurves.Empty,
) {

    /**
     * The cue after [secondsRidden] seconds of riding: the step that second
     * falls in. Null for a Free Ride or once the Workout's steps are all done.
     */
    fun cue(samples: List<Sample>, live: LiveNumbers, secondsRidden: Int): StepCue? {
        val step = steps.firstOrNull { secondsRidden >= it.startSecond && secondsRidden < it.endSecond } ?: return null
        val readout = StepReadout(step.kind, step.watts, step.endSecond - secondsRidden)
        if (matched(step)) {
            val cadenceBand = live.resistance?.let { cadenceCurves.band(step.watts, it) }
            // The watts the Telemetry Overlay shows and colours, so both go by one number.
            val watts = live.watts?.let { smoothedWatts(samples) ?: it }
            return StepCue(
                readout = readout,
                knobHint = null,
                secondsInBand = secondsInBand(step, samples),
                change = cadenceBand?.let { cadenceChange(live.cadenceRpm, it, watts, step.watts, wattsFirst = true) },
                matched = true,
                cadenceBand = cadenceBand,
            )
        }
        val knobHint = knobHints.hint(step.watts, step.cadence)
        return StepCue(
            readout = readout,
            knobHint = knobHint,
            secondsInBand = secondsInBand(step, samples),
            change = change(samples, live, step, secondsRidden, knobHint),
        )
    }

    /** Endurance steps and Hills climbs keep their fixed Cadence Bands; every other step is matched to the knob. */
    private fun matched(step: WorkoutStep): Boolean =
        family != null && family != WorkoutFamily.Endurance && step.kind != StepKind.Climb

    private fun change(samples: List<Sample>, live: LiveNumbers, step: WorkoutStep, secondsRidden: Int, knobHint: KnobHint?): Change? {
        heartRateChange(samples, step, secondsRidden)?.let { return it }
        val change = stepChange(live, step, knobHint)
        // Once smoothed HR drives the block it wins over the watt band: no knob
        // cue either way, so a rider eased off by an HR cue is never cued back
        // up against drift. Cadence is still cued.
        val hrDrives = hrCueWindow(step, secondsRidden) && smoothedHr(samples, secondsRidden - 1) != null
        return if (hrDrives) change as? Change.Cadence else change
    }

    /**
     * The cadence cue first; failing that, the knob cue when the watts are out
     * of band. A step that asks for watts first cues nothing while they are in
     * band, and no cadence that would push them further out.
     */
    private fun stepChange(live: LiveNumbers, step: WorkoutStep, knobHint: KnobHint?): Change? {
        val watts = live.watts
        cadenceChange(live.cadenceRpm, step.cadence, watts, step.watts, step.asksForWattsFirst)?.let { return it }
        if (watts == null || watts.toDouble() in step.watts) return null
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
        // The last Sample before minute 10 is the first that can cue, so a cue shows as the ride clock reaches it.
        for (second in HR_CUE_START_SECOND - 1 until secondsRidden) {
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
            val target = watts + direction.sign * HR_CUE_WATTS
            val from = knobHints.knobFor(watts.toDouble(), cadence)
            val to = knobHints.knobFor(target.toDouble(), cadence)
            if (from != null && to != null && from != to) abs(to - from) else null
        } else {
            null
        }
        return Change.HeartRate(direction, HR_CUE_WATTS, knobSteps)
    }

    /** HR cues belong to an Endurance block, from minute 10 of the ride. */
    private fun hrCueWindow(step: WorkoutStep, secondsRidden: Int): Boolean =
        family == WorkoutFamily.Endurance && step.kind == StepKind.EnduranceBlock && secondsRidden >= HR_CUE_START_SECOND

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

    /** The band the cue holds to: one bpm inside each edge of the rider's Endurance HR band, 121–129 for the default. */
    private val cueInsetBpm = if (hrBand.highBpm - hrBand.lowBpm >= 2) 1 else 0
    private val cueLowBpm = hrBand.lowBpm + cueInsetBpm
    private val cueHighBpm = hrBand.highBpm - cueInsetBpm
}

/**
 * The cue back into [band], or null when there is none to give. With
 * [wattsFirst], watts in [wattBand] need nothing, and there is no cue that
 * would push them further out; with no watts, the cadence is judged alone.
 * The cue goes by this in every step, and the Telemetry Overlay in matched
 * steps; it colours the other steps by its own rule.
 */
internal fun cadenceChange(
    cadenceRpm: Double?,
    band: CadenceBand,
    watts: Int?,
    wattBand: WattBand,
    wattsFirst: Boolean,
): Change.Cadence? {
    val change = when {
        cadenceRpm == null -> return null
        cadenceRpm < band.lowRpm -> Change.Cadence(Direction.Up, band.lowRpm)
        cadenceRpm > band.highRpm -> Change.Cadence(Direction.Down, band.highRpm)
        else -> return null
    }
    if (!wattsFirst || watts == null) return change
    val wattsNeed = when {
        watts < wattBand.low -> Direction.Up
        watts > wattBand.high -> Direction.Down
        else -> return null
    }
    return change.takeIf { it.direction == wattsNeed }
}

/** HR is averaged over about 10 s before it cues, so a single Sample never triggers one. */
private const val HR_SMOOTHING_SECONDS = 10
private const val HR_SMOOTHING_MIN_SAMPLES = 5

/** No HR cues before this second of the ride clock, where the Watts at Target HR window starts too. */
private val HR_CUE_START_SECOND = TARGET_HR_WINDOW_SECONDS.first

/** Each HR cue asks for about 10–15 W, roughly 4–6 bpm at the rider's HR gain. */
private const val HR_CUE_WATTS = 15

/** At least this long between HR cues, so the rider is not chased by HR's lag. */
private const val HR_CUE_LOCKOUT_SECONDS = 90

/** How long a cue stays on screen; long enough to read while riding, short enough not to nag. */
private const val HR_CUE_VISIBLE_SECONDS = 15
