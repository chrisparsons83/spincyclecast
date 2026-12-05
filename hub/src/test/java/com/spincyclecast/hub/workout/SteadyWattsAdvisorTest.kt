package com.spincyclecast.hub.workout

import com.spincyclecast.hub.ride.RideSummary
import com.spincyclecast.hub.storage.Ride
import com.spincyclecast.hub.storage.RideMode
import com.spincyclecast.hub.storage.RideStatus
import com.spincyclecast.hub.storage.WorkoutFamily
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SteadyWattsAdvisorTest {

    private val firstDay = Instant.parse("2026-11-02T02:00:00Z")

    private fun endurance(day: Int, wattsAtTargetHr: Double?, nudgeWatts: Int = 0, withStrap: Boolean = true) =
        ride(day, WorkoutFamily.Endurance, wattsAtTargetHr, nudgeWatts, withStrap)

    private fun ride(
        day: Int,
        family: WorkoutFamily?,
        wattsAtTargetHr: Double? = null,
        nudgeWatts: Int = 0,
        withStrap: Boolean = true,
    ) = Ride(
        startedAt = firstDay + Duration.ofDays(day.toLong()),
        timeZone = "America/Los_Angeles",
        mode = if (family == null) RideMode.FreeRide else RideMode.Workout,
        workoutFamily = family,
        steadyWatts = if (family == null) null else 125,
        nudgeWatts = if (family == null) null else nudgeWatts,
        status = RideStatus.Complete,
        summary = RideSummary(
            secondsRidden = 3600, kilojoules = 450.0, kilocalories = 448.0, averageWatts = 125.0, peakWatts = 160,
            averageHeartRateBpm = if (withStrap) 124.0 else null, maxHeartRateBpm = if (withStrap) 131 else null,
            averageCadenceRpm = 85.0, wattsAtTargetHr = wattsAtTargetHr,
        ),
    )

    /** Six qualifying Endurance rides two days apart, ending on day 10, with these Watts at Target HR. */
    private fun sixRides(vararg wattsAtTargetHr: Double): List<Ride> =
        wattsAtTargetHr.mapIndexed { index, watts -> endurance(day = index * 2, wattsAtTargetHr = watts) }

    private fun advise(rides: List<Ride>, steadyWatts: Int? = 125): SteadyWattsAdvice =
        adviseSteadyWatts(rides.last(), rides.dropLast(1), steadyWatts)

    @Test
    fun `six qualifying Endurance rides averaging 5 W over Steady Watts offer a raise`() {
        val advice = advise(sixRides(128.0, 130.0, 131.0, 133.0, 129.0, 135.0))

        assertEquals(
            SteadyWattsOffer(fromWatts = 125, toWatts = 130, reason = SteadyWattsOfferReason.Evidence, evidenceWatts = 131.0),
            advice.offer,
        )
        assertNull(advice.notEvidence)
    }

    @Test
    fun `the average is rounded to 5 W and offered only when it is at least 5 W away`() {
        assertNull(advise(sixRides(127.0, 127.0, 128.0, 127.0, 128.0, 127.0)).offer, "127.33 W rounds to 125 W")
        assertEquals(130, advise(sixRides(127.0, 128.0, 127.0, 128.0, 127.0, 128.0)).offer?.toWatts, "127.5 W rounds to 130 W")
        assertNull(advise(sixRides(130.0, 130.0, 130.0, 130.0, 130.0, 130.0), steadyWatts = 127).offer, "130 W is 3 W from 127 W")
    }

    @Test
    fun `an average below Steady Watts offers a lower one`() {
        val offer = advise(sixRides(118.0, 117.0, 119.0, 120.0, 116.0, 118.0)).offer

        assertEquals(125, offer?.fromWatts)
        assertEquals(120, offer?.toWatts)
    }

    @Test
    fun `nothing is offered until there are six qualifying rides`() {
        assertNull(advise(sixRides(140.0, 140.0, 140.0, 140.0, 140.0, 140.0).drop(1)).offer)
    }

    @Test
    fun `only the last six qualifying Endurance rides count, skipping rides that are not evidence`() {
        val rides = listOf(
            endurance(day = 0, wattsAtTargetHr = 100.0),
            endurance(day = 1, wattsAtTargetHr = 140.0),
            endurance(day = 2, wattsAtTargetHr = 140.0),
            ride(day = 3, family = WorkoutFamily.Intervals),
            endurance(day = 4, wattsAtTargetHr = 100.0, nudgeWatts = -10),
            endurance(day = 5, wattsAtTargetHr = 140.0),
            ride(day = 6, family = null),
            endurance(day = 7, wattsAtTargetHr = null, withStrap = false),
            endurance(day = 8, wattsAtTargetHr = 140.0),
            endurance(day = 9, wattsAtTargetHr = 140.0),
            endurance(day = 10, wattsAtTargetHr = 140.0),
        )

        assertEquals(140, advise(rides).offer?.toWatts)
    }

    @Test
    fun `rides that are not evidence never offer a change and say why`() {
        val history = sixRides(140.0, 140.0, 140.0, 140.0, 140.0, 140.0)
        val cases = mapOf(
            ride(day = 11, family = null) to NotEvidence.FreeRide,
            ride(day = 11, family = WorkoutFamily.Intervals) to NotEvidence.IntensityFamily,
            ride(day = 11, family = WorkoutFamily.Hills) to NotEvidence.IntensityFamily,
            ride(day = 11, family = WorkoutFamily.Variance) to NotEvidence.IntensityFamily,
            endurance(day = 11, wattsAtTargetHr = 140.0, nudgeWatts = 5) to NotEvidence.Nudged,
            endurance(day = 11, wattsAtTargetHr = null, withStrap = false) to NotEvidence.NoHrStrap,
            endurance(day = 11, wattsAtTargetHr = null) to NotEvidence.NoWattsAtTargetHr,
        )

        for ((ride, reason) in cases) {
            val advice = adviseSteadyWatts(ride, history, steadyWatts = 125)
            assertNull(advice.offer, "$reason")
            assertEquals(reason, advice.notEvidence)
        }
    }

    @Test
    fun `14 or more days since the last ride, a Free Ride included, offer 5 percent less`() {
        val history = listOf(endurance(day = 0, wattsAtTargetHr = 125.0), ride(day = 3, family = null))

        assertNull(adviseSteadyWatts(ride(day = 16, family = WorkoutFamily.Hills), history, steadyWatts = 125).offer, "13 days")

        val advice = adviseSteadyWatts(ride(day = 17, family = WorkoutFamily.Hills), history, steadyWatts = 125)
        assertEquals(
            SteadyWattsOffer(fromWatts = 125, toWatts = 119, reason = SteadyWattsOfferReason.GapCut, daysOff = 14),
            advice.offer,
        )
    }

    @Test
    fun `a gap cut comes before the evidence`() {
        val rides = sixRides(140.0, 140.0, 140.0, 140.0, 140.0) + endurance(day = 30, wattsAtTargetHr = 140.0)

        assertEquals(SteadyWattsOfferReason.GapCut, advise(rides).offer?.reason)
    }

    @Test
    fun `the first ride ever has no gap to cut`() {
        assertNull(adviseSteadyWatts(ride(day = 0, family = null), emptyList(), steadyWatts = 125).offer)
    }

    @Test
    fun `nothing is offered before the rider has set Steady Watts`() {
        val history = listOf(ride(day = 0, family = null))

        assertNull(adviseSteadyWatts(ride(day = 20, family = null), history, steadyWatts = null).offer)
    }
}
