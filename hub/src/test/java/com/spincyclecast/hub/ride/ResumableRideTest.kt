package com.spincyclecast.hub.ride

import com.spincyclecast.hub.storage.Pause
import com.spincyclecast.hub.storage.Ride
import com.spincyclecast.hub.storage.RideMode
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals

class ResumableRideTest {

    private val startedAt = Instant.parse("2026-12-03T18:40:00Z")
    private val ride = Ride(id = 1, startedAt = startedAt, timeZone = "America/Los_Angeles", mode = RideMode.FreeRide)

    @Test
    fun `a ride that was riding stopped its ridden seconds and paused time after it started`() {
        val pauses = listOf(
            Pause(rideId = 1, startedAt = startedAt.plusMillis(60_400), endedAt = startedAt.plusMillis(90_900)),
            Pause(rideId = 1, startedAt = startedAt.plusMillis(150_900), endedAt = startedAt.plusMillis(170_400)),
        )

        val resumable = resumableRide(ride, sampleCount = 120, pauses = pauses)

        // 120 s ridden plus 30.5 s and 19.5 s paused: the part seconds add up.
        assertEquals(startedAt.plusSeconds(170), resumable.stoppedAt)
        assertEquals(120, resumable.secondsRidden)
    }

    @Test
    fun `a ride that was paused stopped where the pause began`() {
        val pauses = listOf(Pause(rideId = 1, startedAt = startedAt.plusSeconds(120)))

        val resumable = resumableRide(ride, sampleCount = 120, pauses = pauses)

        assertEquals(startedAt.plusSeconds(120), resumable.stoppedAt)
    }
}
