package com.spincyclecast.hub.history

import com.spincyclecast.hub.queue.QueuedVideo
import com.spincyclecast.hub.settings.HrBand
import com.spincyclecast.hub.storage.Ride
import com.spincyclecast.hub.storage.Sample
import com.spincyclecast.hub.storage.WorkoutFamily
import com.spincyclecast.hub.workout.CadenceBand
import com.spincyclecast.hub.workout.StepKind
import com.spincyclecast.hub.workout.WattBand
import com.spincyclecast.hub.workout.WorkoutStep
import com.spincyclecast.hub.workout.completedRide
import com.spincyclecast.hub.workout.localDate
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The ride detail screen's numbers, worked out from what a ride stored and the rides before it. */
class RideDetailTest {

    private val monday = LocalDate.parse("2026-11-30")

    private fun Ride.withSummary(
        averageWatts: Double? = null,
        maxHeartRateBpm: Int? = null,
        wattsAtTargetHr: Double? = null,
        stepSecondsInBand: List<Int> = emptyList(),
    ) = copy(
        summary = summary!!.copy(
            averageWatts = averageWatts,
            maxHeartRateBpm = maxHeartRateBpm,
            wattsAtTargetHr = wattsAtTargetHr,
            stepSecondsInBand = stepSecondsInBand,
        ),
    )

    private fun detail(
        ride: Ride,
        before: List<Ride> = emptyList(),
        samples: List<Sample> = emptyList(),
        steps: List<WorkoutStep> = emptyList(),
        queue: List<QueuedVideo> = emptyList(),
    ) = rideDetail(ride, ride.summary!!, samples, steps, queue, before + ride)

    private fun samples(vararg seconds: Pair<Int?, Int?>) = seconds.mapIndexed { second, (watts, heartRate) ->
        Sample(rideId = 1, secondOffset = second, watts = watts, cadenceRpm = null, resistance = null, heartRateBpm = heartRate)
    }

    private fun step(start: Int, end: Int, kind: StepKind = StepKind.Interval) =
        WorkoutStep(start, end, kind, WattBand(150, 160), CadenceBand(85, 95))

    @Test
    fun `an Endurance ride compares its Watts at Target HR with the previous Endurance ride's`() {
        val earlier = completedRide(monday, id = 1, wattsAtTargetHr = 124.0)
        val previous = completedRide(monday.plusDays(1), id = 2, wattsAtTargetHr = 128.4)
        val between = completedRide(monday.plusDays(2), WorkoutFamily.Intervals, id = 3, wattsAtTargetHr = 200.0)
        val ride = completedRide(monday.plusDays(3), id = 4, wattsAtTargetHr = 131.2)
        val later = completedRide(monday.plusDays(4), id = 5, wattsAtTargetHr = 150.0)

        val comparison = detail(ride, before = listOf(later, between, earlier, previous)).comparison

        assertEquals(WattsAtTargetHrChange(previous.localDate(), watts = 3), comparison)
    }

    @Test
    fun `an Endurance ride skips earlier Endurance rides that never reached Watts at Target HR`() {
        val reached = completedRide(monday, id = 1, wattsAtTargetHr = 130.0)
        val strapless = completedRide(monday.plusDays(1), id = 2, wattsAtTargetHr = null)
        val ride = completedRide(monday.plusDays(2), id = 3, wattsAtTargetHr = 126.0)

        assertEquals(
            WattsAtTargetHrChange(reached.localDate(), watts = -4),
            detail(ride, before = listOf(reached, strapless)).comparison,
        )
    }

    @Test
    fun `an Endurance ride with no Watts at Target HR has nothing to compare`() {
        val previous = completedRide(monday, id = 1, wattsAtTargetHr = 130.0)
        val ride = completedRide(monday.plusDays(1), id = 2, wattsAtTargetHr = null)

        assertNull(detail(ride, before = listOf(previous)).comparison)
    }

    @Test
    fun `another family compares average watts and max HR with its previous ride`() {
        val endurance = completedRide(monday, id = 1).withSummary(averageWatts = 100.0, maxHeartRateBpm = 120)
        val previous = completedRide(monday.plusDays(1), WorkoutFamily.Hills, id = 2)
            .withSummary(averageWatts = 141.6, maxHeartRateBpm = 158)
        val ride = completedRide(monday.plusDays(3), WorkoutFamily.Hills, id = 3)
            .withSummary(averageWatts = 138.4, maxHeartRateBpm = 161)

        assertEquals(
            AverageWattsAndMaxHrChange(previous.localDate(), averageWatts = -4, maxHeartRate = 3),
            detail(ride, before = listOf(endurance, previous)).comparison,
        )
    }

    @Test
    fun `a missing figure on either ride leaves it out of the comparison, and none at all leaves out the line`() {
        val previous = completedRide(monday, WorkoutFamily.Variance, id = 1).withSummary(averageWatts = 120.0, maxHeartRateBpm = null)
        val ride = completedRide(monday.plusDays(1), WorkoutFamily.Variance, id = 2).withSummary(averageWatts = 125.0, maxHeartRateBpm = 150)

        assertEquals(
            AverageWattsAndMaxHrChange(previous.localDate(), averageWatts = 5, maxHeartRate = null),
            detail(ride, before = listOf(previous)).comparison,
        )

        val unknown = completedRide(monday.plusDays(2), WorkoutFamily.Variance, id = 3)
        assertNull(detail(unknown, before = listOf(previous, ride.withSummary())).comparison)
    }

    @Test
    fun `the first ride of a family, and a Free Ride, have nothing to compare`() {
        val endurance = completedRide(monday, id = 1, wattsAtTargetHr = 130.0)
        val firstHills = completedRide(monday.plusDays(1), WorkoutFamily.Hills, id = 2).withSummary(averageWatts = 140.0)
        val earlierFreeRide = completedRide(monday.plusDays(1), null, id = 3).withSummary(averageWatts = 100.0)
        val freeRide = completedRide(monday.plusDays(2), null, id = 4).withSummary(averageWatts = 110.0)

        assertNull(detail(firstHills, before = listOf(endurance)).comparison)
        assertNull(detail(freeRide, before = listOf(endurance, earlierFreeRide)).comparison, "a Free Ride has no family")
    }

    @Test
    fun `a ride's time in band adds up its steps against the time ridden in them`() {
        val ride = completedRide(monday, WorkoutFamily.Intervals, id = 1, minutes = 5)
            .withSummary(stepSecondsInBand = listOf(40, 50, 30))
        val steps = listOf(step(0, 120), step(120, 240, StepKind.Recovery), step(240, 600))

        assertEquals(BandTime(seconds = 120, ofSeconds = 300), detail(ride, steps = steps).timeInBand)
    }

    @Test
    fun `a Free Ride has no time in band`() {
        assertNull(detail(completedRide(monday, null, id = 1)).timeInBand)
    }

    @Test
    fun `a strap that dropped out shows a gap, and a ride without a strap shows none`() {
        val withStrap = completedRide(monday, id = 1)
        val gaps = detail(
            withStrap,
            samples = samples(100 to 120, 100 to 121, 100 to null, 100 to null, 100 to 122, null to 122),
        ).traces.signalLostGaps

        assertEquals(
            listOf(SignalLostGap(SignalDevice.HrStrap, startSecond = 2, seconds = 2), SignalLostGap(SignalDevice.Bike, 5, 1)),
            gaps.sortedBy { it.startSecond },
        )

        val strapless = detail(withStrap, samples = samples(100 to null, 100 to null, null to null, 100 to null))
        assertEquals(listOf(SignalLostGap(SignalDevice.Bike, startSecond = 2, seconds = 1)), strapless.traces.signalLostGaps)
    }

    @Test
    fun `only an Endurance ride that stored an HR band has one to shade`() {
        val endurance = completedRide(monday, id = 1).copy(hrBandLowBpm = 118, hrBandHighBpm = 128)
        val hills = completedRide(monday, WorkoutFamily.Hills, id = 2).copy(hrBandLowBpm = 118, hrBandHighBpm = 128)
        val unstored = completedRide(monday, id = 3).copy(hrBandLowBpm = null, hrBandHighBpm = null)

        assertEquals(HrBand(118, 128), detail(endurance).traces.hrBand)
        assertNull(detail(hills).traces.hrBand)
        assertNull(detail(unstored).traces.hrBand)
    }
}
