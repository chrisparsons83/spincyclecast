package com.spincyclecast.hub.ride

import com.spincyclecast.hub.storage.Sample
import com.spincyclecast.hub.workout.CadenceBand
import com.spincyclecast.hub.workout.WattBand
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The rider's own watts-by-cadence curve at each knob, learned from recorded
 * Samples and inverted to give the Cadence Band that makes a step's watts.
 *
 * Only steady riding teaches it, because watts lag cadence: a Sample counts
 * once the cadence has moved by no more than [STEADY_RANGE_RPM] over the last
 * [STEADY_SECONDS] seconds. A curve holds the mean watts at each whole rpm
 * with [MIN_SAMPLES_PER_RPM] such Samples, never falls as the cadence rises,
 * and runs straight between those cadences and up to [MAX_EXTENSION_RPM]
 * beyond them.
 */
class CadenceCurves private constructor(private val curves: Map<Int, CadenceCurve>) {

    /** The cadences that make [watts] with the knob at [knob]; null when the knob's curve doesn't reach both ends. */
    fun band(watts: WattBand, knob: Int): CadenceBand? {
        val curve = curves[knob] ?: return null
        val low = curve.rpmFor(watts.low.toDouble()) ?: return null
        val high = curve.rpmFor(watts.high.toDouble()) ?: return null
        return CadenceBand(low.roundToInt(), high.roundToInt())
    }

    companion object {
        /** Nothing learned yet. */
        val Empty = CadenceCurves(emptyMap())

        /** Learns the curves from recorded Samples, of any number of rides and in any order. */
        fun learnedFrom(samples: List<Sample>): CadenceCurves {
            val tallies = mutableMapOf<Int, MutableMap<Int, WattsTally>>()
            for (ride in samples.groupBy { it.rideId }.values) {
                val cadences = ride.associate { it.secondOffset to it.cadenceRpm }
                for (sample in ride) {
                    val watts = sample.watts ?: continue
                    val knob = sample.resistance ?: continue
                    val cadenceRpm = sample.cadenceRpm ?: continue
                    if (cadenceRpm <= 0 || knob <= 0 || !steadyAt(sample.secondOffset, cadences)) continue
                    tallies.getOrPut(knob) { mutableMapOf() }
                        .getOrPut(cadenceRpm.roundToInt()) { WattsTally() }
                        .add(watts)
                }
            }
            val curves = tallies.mapValues { (_, byRpm) ->
                byRpm.entries
                    .filter { it.value.count >= MIN_SAMPLES_PER_RPM }
                    .map { CurvePoint(it.key, it.value.mean(), it.value.count) }
                    .sortedBy { it.rpm }
                    .neverFalling()
            }
            // One cadence has no trend to follow.
            return CadenceCurves(curves.filterValues { it.size >= 2 }.mapValues { CadenceCurve(it.value) })
        }

        private fun steadyAt(second: Int, cadences: Map<Int, Double?>): Boolean {
            val window = (second - STEADY_SECONDS + 1..second).map { cadences[it] ?: return false }
            return window.max() - window.min() <= STEADY_RANGE_RPM
        }
    }
}

/** The mean watts of the [sampleCount] Samples ridden at [rpm]. */
private data class CurvePoint(val rpm: Int, val watts: Double, val sampleCount: Int)

/** One knob's curve: at least two points, by rising cadence, with watts that never fall. */
private class CadenceCurve(private val points: List<CurvePoint>) {

    /** The cadence that makes [watts]; null further beyond the learned cadences than the curve reaches. */
    fun rpmFor(watts: Double): Double? {
        val slowest = points.first()
        val fastest = points.last()
        return when {
            watts < slowest.watts -> extended(slowest, points.drop(1), watts)
            watts > fastest.watts -> extended(fastest, points.dropLast(1).asReversed(), watts)
            else -> between(watts)
        }
    }

    private fun between(watts: Double): Double {
        val above = points.indexOfFirst { it.watts >= watts }
        if (above == 0) return points.first().rpm.toDouble()
        val lower = points[above - 1]
        val upper = points[above]
        return lower.rpm + (watts - lower.watts) / (upper.watts - lower.watts) * (upper.rpm - lower.rpm)
    }

    /**
     * Carries the curve on past [end] at its local trend: the slope to it from
     * the furthest of [inward], nearest first, within [MAX_EXTENSION_RPM], or
     * from the nearest when none is that close.
     */
    private fun extended(end: CurvePoint, inward: List<CurvePoint>, watts: Double): Double? {
        val from = inward.lastOrNull { abs(it.rpm - end.rpm) <= MAX_EXTENSION_RPM } ?: inward.first()
        val wattsPerRpm = (end.watts - from.watts) / (end.rpm - from.rpm)
        if (wattsPerRpm <= 0) return null
        val rpm = end.rpm + (watts - end.watts) / wattsPerRpm
        return rpm.takeIf { abs(it - end.rpm) <= MAX_EXTENSION_RPM }
    }
}

/** Levels each run of points that falls as the cadence rises to its mean over its Samples. */
private fun List<CurvePoint>.neverFalling(): List<CurvePoint> {
    val runs = mutableListOf<List<CurvePoint>>()
    for (point in this) {
        var run = listOf(point)
        while (runs.isNotEmpty() && runs.last().meanWatts() > run.meanWatts()) run = runs.removeAt(runs.lastIndex) + run
        runs += run
    }
    return runs.flatMap { run ->
        val mean = run.meanWatts()
        run.map { it.copy(watts = mean) }
    }
}

private fun List<CurvePoint>.meanWatts(): Double = sumOf { it.watts * it.sampleCount } / sumOf { it.sampleCount }

/** How long the cadence must have held before a Sample's watts belong to it. */
private const val STEADY_SECONDS = 5

/** How far the cadence may move over [STEADY_SECONDS] and still count as held. */
private const val STEADY_RANGE_RPM = 2.0

/** Steady Samples at one rpm before its mean watts is trusted. */
private const val MIN_SAMPLES_PER_RPM = 5

/** How far beyond the learned cadences a curve is carried. */
private const val MAX_EXTENSION_RPM = 5
