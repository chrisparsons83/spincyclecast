package com.spincyclecast.hub.ride

import com.spincyclecast.hub.storage.Sample
import kotlin.math.floor
import kotlin.math.roundToInt

/** The watts the rider's bike gave at each cadence with the knob at 32, as measured on their first Intervals ride. */
val MEASURED_WATTS_AT_KNOB_32: Map<Int, Double> = mapOf(
    57 to 75.3, 58 to 77.3, 59 to 79.4, 60 to 81.6, 61 to 84.2, 62 to 86.1, 63 to 88.2, 64 to 90.0, 65 to 92.4, 66 to 94.3,
    67 to 96.2, 68 to 98.2, 69 to 100.7, 70 to 102.9, 71 to 105.3, 72 to 107.5, 73 to 109.5, 74 to 111.8, 75 to 113.8,
    76 to 115.8, 77 to 118.3, 78 to 121.2, 79 to 124.3, 80 to 126.0, 81 to 128.3, 82 to 129.9, 83 to 131.8, 84 to 133.3,
    85 to 135.2, 86 to 136.9, 87 to 138.9, 88 to 141.1, 95 to 158.2, 96 to 160.4, 97 to 163.5, 98 to 165.6, 100 to 173.2,
    101 to 176.8, 102 to 180.8, 103 to 184.7, 104 to 189.7, 105 to 194.4, 106 to 199.6, 107 to 205.1,
)

/** Samples of [MEASURED_WATTS_AT_KNOB_32], or of any other curve, as ride [rideId] would have recorded them. */
fun measuredSamples(rideId: Long = 1, knob: Int = 32, curve: Map<Int, Double> = MEASURED_WATTS_AT_KNOB_32): List<Sample> =
    curve.entries.flatMapIndexed { block, (rpm, watts) -> steadySamples(rpm, watts, knob, rideId, from = block * 100) }

/**
 * A stretch held at [cadenceRpm]: four seconds settling, then [steadySeconds]
 * of steady riding whose whole watts average [watts] to a tenth when there are
 * ten of them.
 */
fun steadySamples(
    cadenceRpm: Int,
    watts: Double,
    knob: Int = 32,
    rideId: Long = 1,
    from: Int = 0,
    steadySeconds: Int = 10,
): List<Sample> {
    val whole = floor(watts).toInt()
    val tenths = ((watts - whole) * 10).roundToInt()
    return List(4 + steadySeconds) { second ->
        val oneMore = second - 4 in 0 until tenths
        Sample(rideId, from + second, if (oneMore) whole + 1 else whole, cadenceRpm.toDouble(), knob, heartRateBpm = null)
    }
}
