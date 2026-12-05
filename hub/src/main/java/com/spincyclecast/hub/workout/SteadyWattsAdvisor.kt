package com.spincyclecast.hub.workout

import com.spincyclecast.hub.storage.Ride
import com.spincyclecast.hub.storage.RideMode
import com.spincyclecast.hub.storage.SteadyWattsChangeReason
import com.spincyclecast.hub.storage.WorkoutFamily
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * A change to Steady Watts offered after a ride, saved on the ride with the
 * rider's answer. It only changes Steady Watts if the rider accepts it.
 */
data class SteadyWattsOffer(
    val fromWatts: Int,
    val toWatts: Int,
    val reason: SteadyWattsOfferReason,
    /** For an [SteadyWattsOfferReason.Evidence] offer: the unrounded average Watts at Target HR. */
    val evidenceWatts: Double? = null,
    /** For a [SteadyWattsOfferReason.GapCut]: the days since the ride before. */
    val daysOff: Int? = null,
    /** Null until the rider answers. */
    val answer: SteadyWattsOfferAnswer? = null,
)

enum class SteadyWattsOfferReason(val changeReason: SteadyWattsChangeReason) {
    /** Watts at Target HR over the last qualifying Endurance rides. */
    Evidence(SteadyWattsChangeReason.AcceptedSuggestion),

    /** A long break since the last ride. */
    GapCut(SteadyWattsChangeReason.AcceptedGapCut),
}

enum class SteadyWattsOfferAnswer { Accepted, NotNow }

/** Why a ride can't be evidence for changing Steady Watts, so its summary can say so. */
enum class NotEvidence { FreeRide, IntensityFamily, Nudged, NoHrStrap, NoWattsAtTargetHr }

/** What the advisor made of a ride: the offer, if any, and why the ride isn't evidence, if it isn't. */
data class SteadyWattsAdvice(val offer: SteadyWattsOffer?, val notEvidence: NotEvidence?)

/**
 * Decides whether to offer a change to [steadyWatts] after [ride], given the
 * finished rides; only those that started before [ride] count.
 *
 * After [GAP_CUT_DAYS] or more days since the ride before (of any kind), it
 * offers [GAP_CUT_SHARE] less, so the rider comes back gently. Otherwise only
 * a ride that is itself evidence can offer a change: the average Watts at
 * Target HR over the last [EVIDENCE_RIDES] evidence rides, rounded to
 * [ROUND_TO_WATTS], when that is [MIN_CHANGE_WATTS] or more from Steady Watts. Most rides offer nothing.
 */
fun adviseSteadyWatts(ride: Ride, earlierRides: List<Ride>, steadyWatts: Int?): SteadyWattsAdvice {
    val notEvidence = ride.notEvidence()
    val earlier = earlierRides.filter { it.startedAt < ride.startedAt }.sortedByDescending { it.startedAt }
    if (steadyWatts == null) return SteadyWattsAdvice(offer = null, notEvidence = notEvidence)
    val offer = gapCut(ride, earlier.firstOrNull(), steadyWatts)
        ?: if (notEvidence == null) evidenceOffer(ride, earlier, steadyWatts) else null
    return SteadyWattsAdvice(offer, notEvidence)
}

private fun gapCut(ride: Ride, previous: Ride?, steadyWatts: Int): SteadyWattsOffer? {
    previous ?: return null
    val daysOff = ChronoUnit.DAYS.between(previous.localDate(), ride.localDate()).toInt()
    if (daysOff < GAP_CUT_DAYS) return null
    val cut = (steadyWatts * (1 - GAP_CUT_SHARE)).roundToInt()
    return SteadyWattsOffer(steadyWatts, cut, SteadyWattsOfferReason.GapCut, daysOff = daysOff)
}

private fun evidenceOffer(ride: Ride, earlier: List<Ride>, steadyWatts: Int): SteadyWattsOffer? {
    val evidence = (listOf(ride) + earlier.filter { it.notEvidence() == null })
        .take(EVIDENCE_RIDES)
        .mapNotNull { it.summary?.wattsAtTargetHr }
    if (evidence.size < EVIDENCE_RIDES) return null
    val average = evidence.average()
    val rounded = (average / ROUND_TO_WATTS).roundToInt() * ROUND_TO_WATTS
    if (abs(rounded - steadyWatts) < MIN_CHANGE_WATTS) return null
    return SteadyWattsOffer(steadyWatts, rounded, SteadyWattsOfferReason.Evidence, evidenceWatts = average)
}

/** Null when the ride is evidence: an Endurance ride, not nudged, with the HR Strap and a Watts at Target HR. */
private fun Ride.notEvidence(): NotEvidence? = when {
    mode == RideMode.FreeRide || workoutFamily == null -> NotEvidence.FreeRide
    workoutFamily != WorkoutFamily.Endurance -> NotEvidence.IntensityFamily
    (nudgeWatts ?: 0) != 0 -> NotEvidence.Nudged
    !hadHrStrap() -> NotEvidence.NoHrStrap
    summary?.wattsAtTargetHr == null -> NotEvidence.NoWattsAtTargetHr
    else -> null
}

/** Whether the HR Strap gave any reading during the ride. */
private fun Ride.hadHrStrap() = summary?.maxHeartRateBpm != null

private fun Ride.localDate() = startedAt.atZone(ZoneId.of(timeZone)).toLocalDate()

/** How many evidence rides the Watts at Target HR average is taken over. */
const val EVIDENCE_RIDES = 6

/** The evidence average is rounded to this before it is offered. */
private const val ROUND_TO_WATTS = 5

/** An evidence offer must move Steady Watts by at least this much. */
private const val MIN_CHANGE_WATTS = 5

private const val GAP_CUT_DAYS = 14
private const val GAP_CUT_SHARE = 0.05
