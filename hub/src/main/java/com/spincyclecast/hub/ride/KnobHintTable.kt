package com.spincyclecast.hub.ride

import com.spincyclecast.hub.storage.Sample
import com.spincyclecast.hub.workout.CadenceBand
import com.spincyclecast.hub.workout.WattBand
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

/** The knob to hold a step's watt band at, and the cadence it holds it at. */
data class KnobHint(val knob: Int, val cadenceRpm: Int)

/**
 * The rider's own resistance × cadence → watts table, learned from recorded
 * Samples and inverted to give a knob for a watt band at a cadence.
 *
 * Samples are binned by cadence; each row holds the mean watts at each
 * resistance. A row is only trusted once it covers [MIN_RESISTANCE_LEVELS]
 * resistances with [MIN_SAMPLES_PER_RESISTANCE] Samples each, and a target is
 * only inverted between learned watts, never extrapolated. Until then there is
 * no hint and steps show watts only.
 */
class KnobHintTable private constructor(private val rows: Map<Int, List<LearnedKnob>>) {

    /**
     * The knob that holds [watts]'s middle at a cadence inside [cadence]:
     * the cadence bin nearest the band's middle that has enough Samples, or
     * null when none does or the band lies outside the learned watts.
     */
    fun hint(watts: WattBand, cadence: CadenceBand): KnobHint? {
        val target = (watts.low + watts.high) / 2.0
        return cadenceBins(cadence)
            .firstNotNullOfOrNull { bin -> rows[bin]?.knobFor(target)?.let { KnobHint(it, bin) } }
    }

    /** The knob for a single wattage at about [cadenceRpm], for translating an HR cue's watts. */
    fun knobFor(watts: Double, cadenceRpm: Double): Int? {
        // The rider's own cadence row, else one row either side: any further and it is no longer the same cadence.
        val bin = cadenceBin(cadenceRpm)
        return listOf(bin, bin - CADENCE_BIN_RPM, bin + CADENCE_BIN_RPM).firstNotNullOfOrNull { rows[it]?.knobFor(watts) }
    }

    companion object {
        /** A table with nothing learned yet. */
        val Empty = KnobHintTable(emptyMap())

        /** Learns the table from the rider's recorded Samples; Samples with an empty field are ignored. */
        fun learnedFrom(samples: List<Sample>): KnobHintTable {
            val tallies = mutableMapOf<Int, MutableMap<Int, WattsTally>>()
            for (sample in samples) {
                val watts = sample.watts ?: continue
                val cadenceRpm = sample.cadenceRpm ?: continue
                val resistance = sample.resistance ?: continue
                if (cadenceRpm <= 0 || resistance <= 0) continue
                tallies.getOrPut(cadenceBin(cadenceRpm)) { mutableMapOf() }
                    .getOrPut(resistance) { WattsTally() }
                    .add(watts)
            }
            val rows = tallies.mapValues { (_, byResistance) ->
                byResistance.entries
                    .filter { it.value.count >= MIN_SAMPLES_PER_RESISTANCE }
                    .map { LearnedKnob(it.key, it.value.mean()) }
                    .sortedBy { it.resistance }
            }.filterValues { it.size >= MIN_RESISTANCE_LEVELS }
            return KnobHintTable(rows)
        }

        /** The running mean watts of one resistance in one cadence row, while learning. */
        private class WattsTally {
            private var sum = 0L
            var count = 0
                private set

            fun add(watts: Int) {
                sum += watts
                count++
            }

            fun mean(): Double = sum.toDouble() / count
        }
    }
}

/** One learned resistance in a cadence row and the mean watts it gave. */
private data class LearnedKnob(val resistance: Int, val watts: Double)

/** The cadence row [cadenceRpm] falls in. */
private fun cadenceBin(cadenceRpm: Double): Int = (cadenceRpm / CADENCE_BIN_RPM).roundToInt() * CADENCE_BIN_RPM

/** The cadence bins in [cadence], nearest its middle first, so the hint reads @ 85 rpm for 80–95. */
private fun cadenceBins(cadence: CadenceBand): List<Int> {
    val first = ceil(cadence.lowRpm / CADENCE_BIN_RPM.toDouble()).toInt() * CADENCE_BIN_RPM
    val bins = generateSequence(first) { it + CADENCE_BIN_RPM }
        .takeWhile { it <= cadence.highRpm }
        .toList()
    val middle = (cadence.lowRpm + cadence.highRpm) / 2.0
    return bins.sortedBy { abs(it - middle) }
}

/** The knob interpolated between the learned resistances for [target]; null outside the learned watts. */
private fun List<LearnedKnob>.knobFor(target: Double): Int? {
    if (target < first().watts || target > last().watts) return null
    return zipWithNext().firstNotNullOfOrNull { (lower, upper) ->
        if (target < lower.watts || target > upper.watts) return@firstNotNullOfOrNull null
        if (upper.watts == lower.watts) return@firstNotNullOfOrNull lower.resistance
        val knob = lower.resistance + (target - lower.watts) / (upper.watts - lower.watts) * (upper.resistance - lower.resistance)
        knob.roundToInt().coerceIn(1, 100)
    }
}

/** The cadence row spacing: the rider's 80–95 rpm band covers four rows. */
private const val CADENCE_BIN_RPM = 5

/** One knob's worth of Samples before its mean watts is trusted. */
private const val MIN_SAMPLES_PER_RESISTANCE = 10

/** At least this many knobs, so a knob is interpolated rather than guessed. */
private const val MIN_RESISTANCE_LEVELS = 3
