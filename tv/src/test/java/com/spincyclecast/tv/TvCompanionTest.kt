package com.spincyclecast.tv

import com.spincyclecast.shared.HubMessage
import com.spincyclecast.shared.PlaylistStatus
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

    private val player = FakeYouTubePlayer()
    private val companion = TvCompanion(player)
    private val rideHub = LinkClient()

    @AfterTest
    fun stop() {
        rideHub.close()
        lateHubs.forEach(LinkClient::close)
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

        link.send(HubMessage.RideStarted())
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

    @Test
    fun `ride start opens the ride's playlist in YouTube's TV app and tells the Ride Hub it opened`() = runBlocking {
        val link = connect()

        link.send(HubMessage.RideStarted(playlistId = "PLride"))

        awaitStatus(link, PlaylistStatus.Opened)
        assertEquals(listOf("PLride"), player.opened)
    }

    @Test
    fun `a playlist YouTube's TV app can't open is reported as failed`() = runBlocking {
        player.installed = false
        val link = connect()

        link.send(HubMessage.RideStarted(playlistId = "PLride"))

        awaitStatus(link, PlaylistStatus.Failed)
    }

    @Test
    fun `a ride with no Ride Queue opens nothing`() = runBlocking {
        val link = connect()

        link.send(HubMessage.RideStarted(playlistId = null))

        awaitStatus(link, PlaylistStatus.None)
        assertEquals(emptyList(), player.opened)
    }

    @Test
    fun `a playlist written after the ride started is opened when it arrives`() = runBlocking {
        val link = connect()

        link.send(HubMessage.RideStarted(playlistId = null))
        awaitStatus(link, PlaylistStatus.None)
        link.send(HubMessage.OpenPlaylist("PLride"))

        awaitStatus(link, PlaylistStatus.Opened)
        assertEquals(listOf("PLride"), player.opened)
    }

    @Test
    fun `a Ride Hub joining late doesn't reopen the playlist already playing`() = runBlocking {
        val first = connect()
        first.send(HubMessage.RideStarted(playlistId = "PLride"))
        awaitStatus(first, PlaylistStatus.Opened)

        val late = assertIs<Handshake.Connected>(LinkClient().also { lateHubs += it }.connect("127.0.0.1", port)).session
        late.send(HubMessage.RideStarted(playlistId = "PLride"))

        awaitStatus(late, PlaylistStatus.Opened)
        assertEquals(listOf("PLride"), player.opened)
    }

    private var port = 0
    private val lateHubs = mutableListOf<LinkClient>()

    private suspend fun connect(): LinkSession {
        port = companion.start()
        return assertIs<Handshake.Connected>(rideHub.connect("127.0.0.1", port)).session
    }

    private suspend fun awaitStatus(link: LinkSession, expected: PlaylistStatus) {
        withTimeout(5.seconds) { link.status.first { it?.playlist == expected } }
    }

    private suspend fun awaitOverlay(expected: TelemetryOverlay) {
        withTimeout(5.seconds) { companion.overlay.first { it == expected } }
    }
}
