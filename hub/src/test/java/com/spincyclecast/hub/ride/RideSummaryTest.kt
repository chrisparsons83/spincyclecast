package com.spincyclecast.hub.ride

import com.spincyclecast.hub.storage.Sample
import kotlin.test.Test
import kotlin.test.assertEquals

class RideSummaryTest {

    private fun sample(second: Int, watts: Int?, cadenceRpm: Double?, heartRateBpm: Int?) =
        Sample(rideId = 1, secondOffset = second, watts = watts, cadenceRpm = cadenceRpm, resistance = 30, heartRateBpm = heartRateBpm)

    @Test
    fun `an hour at 150 W is 540 kJ, about 538 kcal`() {
        val samples = (0 until 3600).map { sample(it, watts = 150, cadenceRpm = 85.0, heartRateBpm = 125) }

        val summary = rideSummary(samples)

        assertEquals(3600, summary.secondsRidden)
        assertEquals(540.0, summary.kilojoules, 1e-9)
        // kcal = kJ / (0.24 × 4.184)
        assertEquals(537.763, summary.kilocalories, 0.001)
    }

    @Test
    fun `averages and peaks leave out empty fields, and every Sample counts as a second ridden`() {
        val samples = listOf(
            sample(0, watts = 100, cadenceRpm = 80.0, heartRateBpm = 120),
            sample(1, watts = 200, cadenceRpm = 90.0, heartRateBpm = null),
            sample(2, watts = null, cadenceRpm = null, heartRateBpm = 130),
            sample(3, watts = 300, cadenceRpm = 85.5, heartRateBpm = 140),
        )

        val summary = rideSummary(samples)

        assertEquals(4, summary.secondsRidden)
        assertEquals(0.6, summary.kilojoules, 1e-9)
        assertEquals(0.5975, summary.kilocalories, 0.0001)
        assertEquals(200.0, summary.averageWatts)
        assertEquals(300, summary.peakWatts)
        assertEquals(130.0, summary.averageHeartRateBpm)
        assertEquals(140, summary.maxHeartRateBpm)
        assertEquals(85.1667, summary.averageCadenceRpm!!, 0.0001)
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
                averageWatts = null, peakWatts = null, averageHeartRateBpm = null, maxHeartRateBpm = null, averageCadenceRpm = null,
            ),
            rideSummary(emptyList()),
        )
    }
}
