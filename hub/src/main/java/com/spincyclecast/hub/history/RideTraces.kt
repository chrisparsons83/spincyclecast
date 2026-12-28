package com.spincyclecast.hub.history

import com.spincyclecast.hub.ride.targetHrBand
import com.spincyclecast.hub.settings.HrBand
import com.spincyclecast.hub.storage.Ride
import com.spincyclecast.hub.storage.Sample

/** The device whose readings went missing in a [SignalLostGap]. */
enum class SignalDevice { Bike, HrStrap }

/**
 * A stretch of a ride when [device] had no fresh reading: [seconds] empty
 * Samples from [startSecond] on, which the ride's charts leave empty and note.
 */
data class SignalLostGap(val device: SignalDevice, val startSecond: Int, val seconds: Int)

/** What a finished ride's watts and HR charts draw, on the ride summary and on ride detail alike. */
data class RideTraces(
    /** Each second's watts as stored, empty where the bike had no fresh reading. */
    val watts: List<Int?> = emptyList(),
    /** Each second's heart rate as stored, empty where the strap had no fresh reading. */
    val heartRates: List<Int?> = emptyList(),
    /** Where the bike or the strap went quiet, in the order they did. */
    val signalLostGaps: List<SignalLostGap> = emptyList(),
    /** The Endurance HR band an Endurance ride was ridden to; null for any other ride. */
    val hrBand: HrBand? = null,
)

/** The traces of [ride], from its stored [samples]. */
fun rideTraces(ride: Ride, samples: List<Sample>): RideTraces {
    val seconds = (samples.maxOfOrNull { it.secondOffset } ?: -1) + 1
    val watts = arrayOfNulls<Int>(seconds).toMutableList()
    val heartRates = arrayOfNulls<Int>(seconds).toMutableList()
    for (sample in samples) {
        watts[sample.secondOffset] = sample.watts
        heartRates[sample.secondOffset] = sample.heartRateBpm
    }
    // A strap that never reported was never worn, which is not a gap.
    val strapGaps = if (heartRates.any { it != null }) emptyGaps(heartRates, SignalDevice.HrStrap) else emptyList()
    return RideTraces(
        watts = watts,
        heartRates = heartRates,
        signalLostGaps = (emptyGaps(watts, SignalDevice.Bike) + strapGaps).sortedBy { it.startSecond },
        hrBand = ride.targetHrBand(),
    )
}

/** Each run of empty seconds in [values] as a gap of [device]. */
private fun emptyGaps(values: List<Int?>, device: SignalDevice): List<SignalLostGap> {
    val gaps = mutableListOf<SignalLostGap>()
    var index = 0
    while (index < values.size) {
        if (values[index] != null) {
            index++
            continue
        }
        val start = index
        while (index < values.size && values[index] == null) index++
        gaps += SignalLostGap(device, start, index - start)
    }
    return gaps
}
