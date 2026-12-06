package com.spincyclecast.tv

import com.spincyclecast.shared.HubMessage
import com.spincyclecast.shared.link.Handshake
import com.spincyclecast.shared.link.LinkClient
import com.spincyclecast.shared.link.LinkSession
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.time.Duration.Companion.seconds

/** The TV Companion driven by the Ride Hub's real end of the link. */
class TvCompanionTest {

    private val companion = TvCompanion()
    private val rideHub = LinkClient()

    @AfterTest
    fun stop() {
        rideHub.close()
        companion.stop()
    }

    @Test
    fun `the overlay is hidden until a ride starts`() = runBlocking {
        companion.start()

        assertEquals(TelemetryOverlay.Hidden, companion.overlay.value)
    }

    @Test
    fun `a ride shows the overlay with the live watts of each frame and ending it hides the overlay`() = runBlocking {
        val link = connect()

        link.send(HubMessage.RideStarted)
        awaitOverlay(TelemetryOverlay.Showing(watts = null))
        link.send(HubMessage.OverlayFrame(watts = 142))
        awaitOverlay(TelemetryOverlay.Showing(watts = 142))
        link.send(HubMessage.OverlayFrame(watts = null))
        awaitOverlay(TelemetryOverlay.Showing(watts = null))
        link.send(HubMessage.OverlayFrame(watts = 180))
        awaitOverlay(TelemetryOverlay.Showing(watts = 180))
        link.send(HubMessage.RideEnded)

        awaitOverlay(TelemetryOverlay.Hidden)
    }

    private suspend fun connect(): LinkSession {
        val port = companion.start()
        return assertIs<Handshake.Connected>(rideHub.connect("127.0.0.1", port)).session
    }

    private suspend fun awaitOverlay(expected: TelemetryOverlay) {
        withTimeout(5.seconds) { companion.overlay.first { it == expected } }
    }
}
