package com.spincyclecast.hub.ride

import com.spincyclecast.hub.settings.HrBand
import com.spincyclecast.hub.storage.Sample
import com.spincyclecast.hub.workout.CadenceBand
import com.spincyclecast.hub.workout.StepKind
import com.spincyclecast.hub.workout.WattBand
import com.spincyclecast.hub.workout.WorkoutStep
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RideSummaryTest {

    private fun sample(second: Int, watts: Int?, cadenceRpm: Double?, heartRateBpm: Int?) =
        Sample(rideId = 1, secondOffset = second, watts = watts, cadenceRpm = cadenceRpm, resistance = 30, heartRateBpm = heartRateBpm)

    private fun samples(watts: List<Int?>): List<Sample> =
        watts.mapIndexed { second, value -> sample(second, watts = value, cadenceRpm = null, heartRateBpm = null) }

    @Test
    fun `an hour at 150 W is 540 kJ, about 538 kcal`() {
        val samples = (0 until 3600).map { sample(it, watts = 150, cadenceRpm = 85.0, heartRateBpm = 125) }

        val summary = rideSummary(samples)

        assertEquals(3600, summary.secondsRidden)
        assertEquals(540.0, summary.kilojoules, 1e-9)
        // kcal = kJ / (0.24 × 4.184)
        assertEquals(537.763, summary.kilocalories, 0.001)
        assertEquals(0, summary.estimatedSeconds)
    }

    @Test
    fun `an isolated missing second is estimated while empty HR and cadence stay out of their averages`() {
        val samples = listOf(
            sample(0, watts = 100, cadenceRpm = 80.0, heartRateBpm = 120),
            sample(1, watts = 200, cadenceRpm = 90.0, heartRateBpm = null),
            sample(2, watts = null, cadenceRpm = null, heartRateBpm = 130),
            sample(3, watts = 300, cadenceRpm = 85.5, heartRateBpm = 140),
        )

        val summary = rideSummary(samples)

        assertEquals(4, summary.secondsRidden)
        // The 1 s gap between 200 W and 300 W is estimated at 250 W.
        assertEquals(0.85, summary.kilojoules, 1e-9)
        assertEquals(0.8465, summary.kilocalories, 0.0001)
        assertEquals(212.5, summary.averageWatts)
        assertEquals(300, summary.peakWatts)
        assertEquals(1, summary.estimatedSeconds)
        assertEquals(130.0, summary.averageHeartRateBpm)
        assertEquals(140, summary.maxHeartRateBpm)
        assertEquals(85.1667, summary.averageCadenceRpm!!, 0.0001)
    }

    @Test
    fun `a gap of 10 s between readings is estimated for kcal and average watts`() {
        val samples = samples(List(10) { 100 } + List(10) { null } + List(10) { 200 })

        val summary = rideSummary(samples)

        assertEquals(30, summary.secondsRidden)
        // 10 s at 100 W + 10 estimated seconds averaging 150 W + 10 s at 200 W.
        assertEquals(4.5, summary.kilojoules, 1e-9)
        assertEquals(150.0, summary.averageWatts)
        assertEquals(200, summary.peakWatts)
        assertEquals(10, summary.estimatedSeconds)
        assertEquals(4.481, summary.kilocalories, 0.001)
    }

    @Test
    fun `a gap of exactly 30 s is estimated`() {
        val samples = samples(List(5) { 100 } + List(30) { null } + List(10) { 200 })

        val summary = rideSummary(samples)

        assertEquals(45, summary.secondsRidden)
        assertEquals(30, summary.estimatedSeconds)
        // 500 J + 30 estimated seconds averaging 150 W + 2000 J.
        assertEquals(7.0, summary.kilojoules, 1e-9)
        assertEquals(155.556, summary.averageWatts!!, 0.001)
        assertEquals(200, summary.peakWatts)
    }

    @Test
    fun `a gap longer than 30 s is left out of kcal and average watts`() {
        val samples = samples(List(5) { 100 } + List(31) { null } + List(10) { 200 })

        val summary = rideSummary(samples)

        assertEquals(46, summary.secondsRidden)
        assertEquals(0, summary.estimatedSeconds)
        assertEquals(2.5, summary.kilojoules, 1e-9)
        assertEquals(166.667, summary.averageWatts!!, 0.001)
        assertEquals(200, summary.peakWatts)
    }

    @Test
    fun `gaps at the start or end have nothing on both sides and are left out`() {
        val summary = rideSummary(samples(List(3) { null } + List(5) { 100 } + List(3) { null }))

        assertEquals(11, summary.secondsRidden)
        assertEquals(0, summary.estimatedSeconds)
        assertEquals(0.5, summary.kilojoules, 1e-9)
        assertEquals(100.0, summary.averageWatts)
    }

    @Test
    fun `a ride without the HR Strap has no HR in its summary`() {
        val summary = rideSummary(listOf(sample(0, watts = 120, cadenceRpm = 82.0, heartRateBpm = null)))

        assertEquals(null, summary.averageHeartRateBpm)
        assertEquals(null, summary.maxHeartRateBpm)
    }

    @Test
    fun `a ride with no Samples sums to nothing`() {
        assertEquals(
            RideSummary(
                secondsRidden = 0, kilojoules = 0.0, kilocalories = 0.0,
                averageWatts = null, peakWatts = null, averageHeartRateBpm = null, maxHeartRateBpm = null,
                averageCadenceRpm = null, estimatedSeconds = 0,
            ),
            rideSummary(emptyList()),
        )
    }

    @Test
    fun `each step counts the seconds its 3-s smoothed watts stayed in band`() {
        val cadence = CadenceBand(80, 95)
        val steps = listOf(
            WorkoutStep(0, 10, StepKind.WarmUp, WattBand(100, 120), cadence),
            WorkoutStep(10, 20, StepKind.EnduranceBlock, WattBand(190, 210), cadence),
            WorkoutStep(20, 30, StepKind.CoolDown, WattBand(100, 120), cadence),
        )
        // A 1 s spike to 200 W lifts the smoothed watts out of band for 3 s;
        // the step change takes 2 s to smooth into the new band; a missing
        // second is smoothed from the seconds before it. The ride ends early,
        // so the cool-down is never ridden.
        val watts = List(4) { 110 } + 200 + List(5) { 110 } + List(5) { 200 } + null + List(4) { 200 }

        val summary = rideSummary(samples(watts), steps)

        assertEquals(listOf(7, 8, 0), summary.stepSecondsInBand)
    }

    @Test
    fun `a Free Ride has no steps to hold`() {
        assertEquals(emptyList(), rideSummary(samples(List(30) { 150 })).stepSecondsInBand)
    }

    private val band = HrBand(120, 130)

    /** Builds a ride second by second from [watts] and [heartRate] at each second offset. */
    private fun ride(seconds: Int, watts: (Int) -> Int?, heartRate: (Int) -> Int?): List<Sample> =
        (0 until seconds).map { sample(it, watts = watts(it), cadenceRpm = 85.0, heartRateBpm = heartRate(it)) }

    @Test
    fun `Watts at Target HR is the mean watts over minutes 10 to 25 while HR was in the Endurance HR band`() {
        // Before minute 10 and after minute 25 the HR is in band but the
        // watts don't count; in the window, the second half is above the band.
        val samples = ride(
            1800,
            watts = { second -> if (second < 1050) 140 else 160 },
            heartRate = { second -> if (second in 1050 until 1500) 135 else 125 },
        )

        assertEquals(140.0, rideSummary(samples, targetHrBand = band).wattsAtTargetHr)
    }

    @Test
    fun `Watts at Target HR estimates watts and HR across gaps of 30 s or less`() {
        // A 10 s bike gap between 140 W and 160 W is estimated at 150 W on
        // average, and a 10 s HR Strap gap between in-band readings is in band.
        val samples = ride(
            1800,
            watts = { second -> if (second in 995 until 1005) null else if (second < 995) 140 else 160 },
            heartRate = { second -> if (second in 1200 until 1210) null else 125 },
        )

        // (395 s × 140 W + 10 s × 150 W + 495 s × 160 W) / 900 s
        val summary = rideSummary(samples, targetHrBand = band)
        assertEquals(151.111, summary.wattsAtTargetHr!!, 0.001)
        assertEquals(20, summary.estimatedSeconds, "both the 10 s bike gap and the 10 s HR gap are estimated")
    }

    @Test
    fun `an estimated HR second that is out of band is not counted as estimated`() {
        // A strap blip while HR is high: those seconds stay out of Watts at
        // Target HR, so filling them in changes no number in the summary.
        val samples = ride(
            1800,
            watts = { 140 },
            heartRate = { second ->
                when (second) {
                    in 700 until 710 -> null
                    in 690 until 720 -> 170
                    else -> 125
                }
            },
        )

        assertEquals(0, rideSummary(samples, targetHrBand = band).estimatedSeconds)
    }

    @Test
    fun `a short HR gap outside the Watts at Target HR window is not counted as estimated`() {
        // Minutes 0–10 of the ride are outside the 10–25 min window, so filling
        // this gap in changes no number in the summary.
        val samples = ride(
            1800,
            watts = { 140 },
            heartRate = { second -> if (second in 200 until 210) null else 125 },
        )

        assertEquals(0, rideSummary(samples, targetHrBand = band).estimatedSeconds)
    }

    @Test
    fun `Watts at Target HR leaves out a gap longer than 30 s`() {
        val samples = ride(
            1800,
            watts = { second -> if (second in 1000 until 1040) null else if (second < 1000) 100 else 200 },
            heartRate = { 125 },
        )

        // (400 s × 100 W + 460 s × 200 W) / 860 s
        assertEquals(153.488, rideSummary(samples, targetHrBand = band).wattsAtTargetHr!!, 0.001)
    }

    @Test
    fun `Watts at Target HR is empty when the ride is not eligible`() {
        val endurance = ride(1800, watts = { 140 }, heartRate = { 125 })
        assertNull(rideSummary(endurance).wattsAtTargetHr, "only an Endurance ride is measured against the band")

        val withoutStrap = ride(1800, watts = { 140 }, heartRate = { null })
        assertNull(rideSummary(withoutStrap, targetHrBand = band).wattsAtTargetHr, "no HR")

        val neverInBand = ride(1800, watts = { 140 }, heartRate = { 140 })
        assertNull(rideSummary(neverInBand, targetHrBand = band).wattsAtTargetHr, "HR never in band")

        val endedBeforeMinute10 = ride(599, watts = { 140 }, heartRate = { 125 })
        assertNull(rideSummary(endedBeforeMinute10, targetHrBand = band).wattsAtTargetHr, "never reached minute 10")
    }
}
