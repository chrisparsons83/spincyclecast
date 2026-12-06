package com.spincyclecast.tv

import com.spincyclecast.shared.HubMessage
import com.spincyclecast.shared.OverlayPlacement
import com.spincyclecast.shared.OverlaySide
import com.spincyclecast.shared.OverlayStatus
import com.spincyclecast.shared.OverlayStep
import com.spincyclecast.shared.PlaylistStatus
import com.spincyclecast.shared.WattRange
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
    private var overlayPermission = true
    private val companion = TvCompanion(player, overlayPermission = { overlayPermission })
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
        awaitOverlay(showing())
        link.send(HubMessage.OverlayFrame(watts = 142))
        awaitOverlay(showing(HubMessage.OverlayFrame(watts = 142)))
        link.send(HubMessage.OverlayFrame(watts = null))
        awaitOverlay(showing(HubMessage.OverlayFrame(watts = null)))
        link.send(HubMessage.OverlayFrame(watts = 180))
        awaitOverlay(showing(HubMessage.OverlayFrame(watts = 180)))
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

    @Test
    fun `ride start docks the overlay to the ride's side with the Workout's steps for the mini profile`() = runBlocking {
        val link = connect()

        link.send(HubMessage.RideStarted(steps = steps, overlay = OverlayPlacement(OverlaySide.Top, visible = true)))

        awaitOverlay(TelemetryOverlay.Showing(OverlaySide.Top, steps, HubMessage.OverlayFrame()))
        awaitOverlayStatus(link, OverlayStatus(permissionGranted = true, OverlaySide.Top, visible = true))
    }

    @Test
    fun `the overlay docks to whichever side the Ride Hub asks, keeping the latest frame`() = runBlocking {
        val link = connect()
        link.send(HubMessage.RideStarted(steps = steps))
        link.send(HubMessage.OverlayFrame(watts = 150))
        awaitOverlay(TelemetryOverlay.Showing(OverlaySide.Right, steps, HubMessage.OverlayFrame(watts = 150)))

        for (side in listOf(OverlaySide.Left, OverlaySide.Bottom, OverlaySide.Top, OverlaySide.Right)) {
            link.send(HubMessage.PlaceOverlay(OverlayPlacement(side, visible = true)))
            awaitOverlay(TelemetryOverlay.Showing(side, steps, HubMessage.OverlayFrame(watts = 150)))
            awaitOverlayStatus(link, OverlayStatus(permissionGranted = true, side, visible = true))
        }
    }

    @Test
    fun `hiding the overlay hides it until it is shown again, still docked to its side`() = runBlocking {
        val link = connect()
        link.send(HubMessage.RideStarted(overlay = OverlayPlacement(OverlaySide.Left, visible = true)))
        awaitOverlay(showing(side = OverlaySide.Left))

        link.send(HubMessage.PlaceOverlay(OverlayPlacement(OverlaySide.Left, visible = false)))
        awaitOverlay(TelemetryOverlay.Hidden)
        awaitOverlayStatus(link, OverlayStatus(permissionGranted = true, OverlaySide.Left, visible = false))
        link.send(HubMessage.OverlayFrame(watts = 160))
        link.send(HubMessage.PlaceOverlay(OverlayPlacement(OverlaySide.Left, visible = true)))

        awaitOverlay(showing(HubMessage.OverlayFrame(watts = 160), side = OverlaySide.Left))
        awaitOverlayStatus(link, OverlayStatus(permissionGranted = true, OverlaySide.Left, visible = true))
    }

    @Test
    fun `a ride can start with the overlay hidden`() = runBlocking {
        val link = connect()

        link.send(HubMessage.RideStarted(overlay = OverlayPlacement(OverlaySide.Bottom, visible = false)))

        awaitOverlayStatus(link, OverlayStatus(permissionGranted = true, OverlaySide.Bottom, visible = false))
        assertEquals(TelemetryOverlay.Hidden, companion.overlay.value)
    }

    @Test
    fun `without the overlay permission nothing is drawn and the Ride Hub is told why`() = runBlocking {
        overlayPermission = false
        val link = connect()

        link.send(HubMessage.RideStarted(overlay = OverlayPlacement(OverlaySide.Left, visible = true)))
        awaitOverlayStatus(link, OverlayStatus(permissionGranted = false, OverlaySide.Left, visible = false))
        link.send(HubMessage.PlaceOverlay(OverlayPlacement(OverlaySide.Top, visible = true)))

        awaitOverlayStatus(link, OverlayStatus(permissionGranted = false, OverlaySide.Top, visible = false))
        assertEquals(TelemetryOverlay.Hidden, companion.overlay.value)
    }

    @Test
    fun `the overlay permission granted mid-ride shows the overlay at the next command`() = runBlocking {
        overlayPermission = false
        val link = connect()
        link.send(HubMessage.RideStarted())
        awaitOverlayStatus(link, OverlayStatus(permissionGranted = false, OverlaySide.Right, visible = false))

        overlayPermission = true
        link.send(HubMessage.PlaceOverlay(OverlayPlacement(OverlaySide.Left, visible = true)))

        awaitOverlay(showing(side = OverlaySide.Left))
        awaitOverlayStatus(link, OverlayStatus(permissionGranted = true, OverlaySide.Left, visible = true))
    }

    @Test
    fun `the overlay permission granted mid-ride shows the overlay at the next frame and the Ride Hub is told`() = runBlocking {
        overlayPermission = false
        val link = connect()
        link.send(HubMessage.RideStarted())
        awaitOverlayStatus(link, OverlayStatus(permissionGranted = false, OverlaySide.Right, visible = false))

        overlayPermission = true
        link.send(HubMessage.OverlayFrame(watts = 150))

        awaitOverlay(showing(HubMessage.OverlayFrame(watts = 150)))
        awaitOverlayStatus(link, OverlayStatus(permissionGranted = true, OverlaySide.Right, visible = true))
    }

    @Test
    fun `the overlay permission revoked mid-ride hides the overlay at the next frame and the Ride Hub is told`() = runBlocking {
        val link = connect()
        link.send(HubMessage.RideStarted())
        awaitOverlayStatus(link, OverlayStatus(permissionGranted = true, OverlaySide.Right, visible = true))

        overlayPermission = false
        link.send(HubMessage.OverlayFrame(watts = 150))

        awaitOverlay(TelemetryOverlay.Hidden)
        awaitOverlayStatus(link, OverlayStatus(permissionGranted = false, OverlaySide.Right, visible = false))
    }

    private val steps = listOf(
        OverlayStep(0, 480, WattRange(80, 95), colorArgb = 0xFF3B7DD8.toInt()),
        OverlayStep(480, 2400, WattRange(133, 147), colorArgb = 0xFFF2C14E.toInt()),
    )

    private fun showing(frame: HubMessage.OverlayFrame = HubMessage.OverlayFrame(), side: OverlaySide = OverlaySide.Right) =
        TelemetryOverlay.Showing(side, steps = emptyList(), frame = frame)

    private suspend fun awaitOverlayStatus(link: LinkSession, expected: OverlayStatus) {
        withTimeout(5.seconds) { link.status.first { it?.overlay == expected } }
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
