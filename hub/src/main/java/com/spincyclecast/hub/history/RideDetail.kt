package com.spincyclecast.hub.history

import com.spincyclecast.hub.queue.QueuedVideo
import com.spincyclecast.hub.ride.RideSummary
import com.spincyclecast.hub.storage.Ride
import com.spincyclecast.hub.storage.Sample
import com.spincyclecast.hub.storage.WorkoutFamily
import com.spincyclecast.hub.storage.nudgedSteadyWatts
import com.spincyclecast.hub.workout.SteadyWattsOffer
import com.spincyclecast.hub.workout.WorkoutShape
import com.spincyclecast.hub.workout.WorkoutStep
import com.spincyclecast.hub.workout.localDate
import java.time.LocalDate
import kotlin.math.roundToInt

/** The device whose readings went missing in a [SignalLostGap]. */
enum class SignalDevice { Bike, HrStrap }

/**
 * A stretch of a ride when [device] had no fresh reading: [seconds] empty
 * Samples from [startSecond] on, which the detail screen leaves empty and notes.
 */
data class SignalLostGap(val device: SignalDevice, val startSecond: Int, val seconds: Int)

/** [seconds] of a Workout's steps held in their watt band, out of the [ofSeconds] ridden in those steps. */
data class BandTime(val seconds: Int, val ofSeconds: Int)

/** How a ride went against the previous ride of its Workout Family, as whole-number changes. */
sealed interface RideComparison {
    /** The date of the previous ride compared with. */
    val previousDate: LocalDate
}

/** An Endurance ride's Watts at Target HR, [watts] up or down on the previous Endurance ride's. */
data class WattsAtTargetHrChange(override val previousDate: LocalDate, val watts: Int) : RideComparison

/**
 * Another family's average watts and max HR, up or down on the previous ride
 * of the family; null for a figure either ride lacks.
 */
data class AverageWattsAndMaxHrChange(
    override val previousDate: LocalDate,
    val averageWatts: Int?,
    val maxHeartRate: Int?,
) : RideComparison

/** Everything the ride detail screen shows about one finished ride, worked out from what was stored. */
data class RideDetail(
    val rideId: Long,
    val date: LocalDate,
    /** Null for a Free Ride. */
    val family: WorkoutFamily?,
    /** Null for a Free Ride and for Endurance. */
    val shape: WorkoutShape?,
    val summary: RideSummary,
    /** The Workout's frozen steps, for the profile behind the traces; none for a Free Ride. */
    val steps: List<WorkoutStep>,
    /** The Steady Watts the steps were scaled from, nudge included; null for a Free Ride. */
    val nudgedSteadyWatts: Int?,
    /** Each second's watts as stored, empty where the bike had no fresh reading. */
    val watts: List<Int?>,
    /** Each second's heart rate as stored, empty where the strap had no fresh reading. */
    val heartRates: List<Int?>,
    /** Where the bike or the strap went quiet, in the order they did. */
    val signalLostGaps: List<SignalLostGap>,
    /** Seconds held in band across the steps; null for a Free Ride, which has none. */
    val timeInBand: BandTime?,
    /** Against the previous ride of the same family; null for a Free Ride, a first ride and a ride with nothing to compare. */
    val comparison: RideComparison?,
    /** The videos the rider queued, not counting the Fallback Channel that ends every queue. */
    val videos: Int,
    /** The change to Steady Watts offered after this ride, once answered. */
    val steadyWattsOffer: SteadyWattsOffer?,
)

/**
 * The detail of [ride], a finished ride with its [summary], [samples], frozen
 * [steps] and Ride Queue [queue], among the [completed] rides in history. An offer is shown only once answered, as it
 * can no longer be answered from here.
 */
fun rideDetail(
    ride: Ride,
    summary: RideSummary,
    samples: List<Sample>,
    steps: List<WorkoutStep>,
    queue: List<QueuedVideo>,
    completed: List<Ride>,
): RideDetail {
    val seconds = (samples.maxOfOrNull { it.secondOffset } ?: -1) + 1
    val watts = arrayOfNulls<Int>(seconds).toMutableList()
    val heartRates = arrayOfNulls<Int>(seconds).toMutableList()
    for (sample in samples) {
        watts[sample.secondOffset] = sample.watts
        heartRates[sample.secondOffset] = sample.heartRateBpm
    }
    // A strap that never reported was never worn, which is not a gap.
    val strapGaps = if (heartRates.any { it != null }) emptyGaps(heartRates, SignalDevice.HrStrap) else emptyList()
    return RideDetail(
        rideId = ride.id,
        date = ride.localDate(),
        family = ride.workoutFamily,
        shape = ride.workoutShape,
        summary = summary,
        steps = steps,
        nudgedSteadyWatts = ride.nudgedSteadyWatts(),
        watts = watts,
        heartRates = heartRates,
        signalLostGaps = (emptyGaps(watts, SignalDevice.Bike) + strapGaps).sortedBy { it.startSecond },
        timeInBand = timeInBand(summary, steps),
        comparison = comparison(ride, summary, completed),
        videos = queue.count { !it.fallbackChannel },
        steadyWattsOffer = ride.steadyWattsOffer?.takeIf { it.answer != null },
    )
}

private fun timeInBand(summary: RideSummary, steps: List<WorkoutStep>): BandTime? {
    if (steps.isEmpty()) return null
    val ridden = steps.sumOf { (minOf(it.endSecond, summary.secondsRidden) - it.startSecond).coerceAtLeast(0) }
    return BandTime(summary.stepSecondsInBand.sum(), ridden)
}

/**
 * [ride] against the latest earlier ride of its family: Watts at Target HR for
 * Endurance, from the latest earlier one that reached it; otherwise average
 * watts and max HR. A Free Ride has no family to compare within.
 */
private fun comparison(ride: Ride, summary: RideSummary, completed: List<Ride>): RideComparison? {
    val family = ride.workoutFamily ?: return null
    val earlier = completed.filter { it.workoutFamily == family && it.startedAt < ride.startedAt && it.summary != null }
        .sortedByDescending { it.startedAt }
    if (family == WorkoutFamily.Endurance) {
        val watts = summary.wattsAtTargetHr ?: return null
        val previous = earlier.firstOrNull { it.summary?.wattsAtTargetHr != null } ?: return null
        val before = previous.summary?.wattsAtTargetHr ?: return null
        return WattsAtTargetHrChange(previous.localDate(), watts.roundToInt() - before.roundToInt())
    }
    val previous = earlier.firstOrNull() ?: return null
    val before = previous.summary ?: return null
    val averageWatts = change(summary.averageWatts?.roundToInt(), before.averageWatts?.roundToInt())
    val maxHeartRate = change(summary.maxHeartRateBpm, before.maxHeartRateBpm)
    if (averageWatts == null && maxHeartRate == null) return null
    return AverageWattsAndMaxHrChange(previous.localDate(), averageWatts, maxHeartRate)
}

private fun change(now: Int?, before: Int?): Int? = if (now == null || before == null) null else now - before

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
