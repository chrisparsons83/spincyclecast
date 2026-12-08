package com.spincyclecast.tv

import com.spincyclecast.shared.HubMessage
import com.spincyclecast.shared.OverlayPlacement
import com.spincyclecast.shared.OverlaySide
import com.spincyclecast.shared.OverlayStatus
import com.spincyclecast.shared.OverlayStep
import com.spincyclecast.shared.PlaylistStatus
import com.spincyclecast.shared.TvMessage
import com.spincyclecast.shared.WattRange
import com.spincyclecast.shared.link.Handshake
import com.spincyclecast.shared.link.LinkClient
import com.spincyclecast.shared.link.LinkSession
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** The TV Companion driven by the Ride Hub's real end of the link. */
class TvCompanionTest {

    private val player = FakeYouTubePlayer()
    private var overlayPermission = true
    private var companion = TvCompanion(player, overlayPermission = { overlayPermission })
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
    fun `a Ride Hub that only says hello is told what the TV shows, and the TV draws nothing`() = runBlocking {
        val link = connect()

        awaitOverlayStatus(link, OverlayStatus(permissionGranted = true, OverlaySide.Right, visible = false))
        assertEquals(PlaylistStatus.None, link.status.value?.playlist)
        delay(200.milliseconds)
        assertEquals(TelemetryOverlay.Hidden, companion.overlay.value)
        assertEquals(null, companion.banner.value)
    }

    @Test
    fun `a Ride Hub that only says hello hears that the TV lacks the overlay permission`() = runBlocking<Unit> {
        overlayPermission = false

        val link = connect()

        awaitOverlayStatus(link, OverlayStatus(permissionGranted = false, OverlaySide.Right, visible = false))
    }

    @Test
    fun `a Ride Hub that says hello after a ride has ended doesn't hear that ride's playlist`() = runBlocking {
        val first = connect()
        first.send(HubMessage.StateSync(playlistId = "PLride"))
        awaitStatus(first, PlaylistStatus.Opened)
        first.send(HubMessage.RideEnded)
        withTimeout(5.seconds) { first.awaitClosed() }

        val next = assertIs<Handshake.Connected>(LinkClient().also { lateHubs += it }.connect("127.0.0.1", port)).session

        assertEquals(PlaylistStatus.None, withTimeout(5.seconds) { next.status.first { it != null } }?.playlist)
    }

    @Test
    fun `a ride shows the overlay with the live watts of each frame and ending it hides the overlay`() = runBlocking {
        val link = connect()

        link.send(HubMessage.StateSync())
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

        link.send(HubMessage.StateSync(playlistId = "PLride"))

        awaitStatus(link, PlaylistStatus.Opened)
        assertEquals(listOf("PLride"), player.opened)
    }

    @Test
    fun `a playlist YouTube's TV app can't open is reported as failed`() = runBlocking {
        player.installed = false
        val link = connect()

        link.send(HubMessage.StateSync(playlistId = "PLride"))

        awaitStatus(link, PlaylistStatus.Failed)
    }

    @Test
    fun `a ride with no Ride Queue opens nothing`() = runBlocking {
        val link = connect()

        link.send(HubMessage.StateSync(playlistId = null))

        awaitStatus(link, PlaylistStatus.None)
        assertEquals(emptyList(), player.opened)
    }

    @Test
    fun `a playlist written after the ride started is opened when it arrives`() = runBlocking {
        val link = connect()

        link.send(HubMessage.StateSync(playlistId = null))
        awaitStatus(link, PlaylistStatus.None)
        link.send(HubMessage.OpenPlaylist("PLride"))

        awaitStatus(link, PlaylistStatus.Opened)
        assertEquals(listOf("PLride"), player.opened)
    }

    @Test
    fun `a Ride Hub joining late doesn't reopen the playlist already playing`() = runBlocking {
        val first = connect()
        first.send(HubMessage.StateSync(playlistId = "PLride"))
        awaitStatus(first, PlaylistStatus.Opened)

        val late = assertIs<Handshake.Connected>(LinkClient().also { lateHubs += it }.connect("127.0.0.1", port)).session
        late.send(HubMessage.StateSync(playlistId = "PLride"))

        awaitStatus(late, PlaylistStatus.Opened)
        assertEquals(listOf("PLride"), player.opened)
    }

    @Test
    fun `ride start docks the overlay to the ride's side with the Workout's steps for the mini profile`() = runBlocking {
        val link = connect()

        link.send(HubMessage.StateSync(steps = steps, overlay = OverlayPlacement(OverlaySide.Top, visible = true)))

        awaitOverlay(TelemetryOverlay.Showing(OverlaySide.Top, steps, HubMessage.OverlayFrame()))
        awaitOverlayStatus(link, OverlayStatus(permissionGranted = true, OverlaySide.Top, visible = true))
    }

    @Test
    fun `the overlay docks to whichever side the Ride Hub asks, keeping the latest frame`() = runBlocking {
        val link = connect()
        link.send(HubMessage.StateSync(steps = steps))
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
        link.send(HubMessage.StateSync(overlay = OverlayPlacement(OverlaySide.Left, visible = true)))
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

        link.send(HubMessage.StateSync(overlay = OverlayPlacement(OverlaySide.Bottom, visible = false)))

        awaitOverlayStatus(link, OverlayStatus(permissionGranted = true, OverlaySide.Bottom, visible = false))
        assertEquals(TelemetryOverlay.Hidden, companion.overlay.value)
    }

    @Test
    fun `without the overlay permission nothing is drawn and the Ride Hub is told why`() = runBlocking {
        overlayPermission = false
        val link = connect()

        link.send(HubMessage.StateSync(overlay = OverlayPlacement(OverlaySide.Left, visible = true)))
        awaitOverlayStatus(link, OverlayStatus(permissionGranted = false, OverlaySide.Left, visible = false))
        link.send(HubMessage.PlaceOverlay(OverlayPlacement(OverlaySide.Top, visible = true)))

        awaitOverlayStatus(link, OverlayStatus(permissionGranted = false, OverlaySide.Top, visible = false))
        assertEquals(TelemetryOverlay.Hidden, companion.overlay.value)
    }

    @Test
    fun `the overlay permission granted mid-ride shows the overlay at the next command`() = runBlocking {
        overlayPermission = false
        val link = connect()
        link.send(HubMessage.StateSync())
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
        link.send(HubMessage.StateSync())
        awaitOverlayStatus(link, OverlayStatus(permissionGranted = false, OverlaySide.Right, visible = false))

        overlayPermission = true
        link.send(HubMessage.OverlayFrame(watts = 150))

        awaitOverlay(showing(HubMessage.OverlayFrame(watts = 150)))
        awaitOverlayStatus(link, OverlayStatus(permissionGranted = true, OverlaySide.Right, visible = true))
    }

    @Test
    fun `the overlay permission revoked mid-ride hides the overlay at the next frame and the Ride Hub is told`() = runBlocking {
        val link = connect()
        link.send(HubMessage.StateSync())
        awaitOverlayStatus(link, OverlayStatus(permissionGranted = true, OverlaySide.Right, visible = true))

        overlayPermission = false
        link.send(HubMessage.OverlayFrame(watts = 150))

        awaitOverlay(TelemetryOverlay.Hidden)
        awaitOverlayStatus(link, OverlayStatus(permissionGranted = false, OverlaySide.Right, visible = false))
    }

    @Test
    fun `without frames the overlay dims with the phone disconnected, then hides, and a new sync brings it back`() = runBlocking {
        companion = TvCompanion(player, { overlayPermission }, dimAfter = 300.milliseconds, hideAfter = 900.milliseconds)
        val link = connect()
        val frame = HubMessage.OverlayFrame(watts = 150)
        link.send(HubMessage.StateSync(frame = frame))
        awaitOverlay(showing(frame))

        awaitOverlay(showing(frame, disconnected = true))
        awaitOverlay(TelemetryOverlay.Hidden)
        link.send(HubMessage.StateSync(frame = HubMessage.OverlayFrame(watts = 170)))

        awaitOverlay(showing(HubMessage.OverlayFrame(watts = 170)))
    }

    @Test
    fun `a frame that arrives while dimmed brings the overlay straight back`() = runBlocking {
        companion = TvCompanion(player, { overlayPermission }, dimAfter = 300.milliseconds, hideAfter = 30.seconds)
        val link = connect()
        link.send(HubMessage.StateSync())
        awaitOverlay(showing(disconnected = true))

        link.send(HubMessage.OverlayFrame(watts = 155))

        awaitOverlay(showing(HubMessage.OverlayFrame(watts = 155)))
    }

    @Test
    fun `a steady stream of frames never dims the overlay`() = runBlocking {
        companion = TvCompanion(player, { overlayPermission }, dimAfter = 400.milliseconds, hideAfter = 30.seconds)
        val link = connect()
        link.send(HubMessage.StateSync())

        repeat(10) {
            link.send(HubMessage.OverlayFrame(watts = 100 + it))
            delay(100)
            assertEquals(false, (companion.overlay.value as TelemetryOverlay.Showing).disconnected)
        }
    }

    @Test
    fun `ending the ride hides the overlay for good`() = runBlocking {
        companion = TvCompanion(player, { overlayPermission }, dimAfter = 200.milliseconds, hideAfter = 400.milliseconds)
        val link = connect()
        link.send(HubMessage.StateSync())
        awaitOverlay(showing())
        link.send(HubMessage.RideEnded)
        awaitOverlay(TelemetryOverlay.Hidden)

        delay(600)

        assertEquals(TelemetryOverlay.Hidden, companion.overlay.value)
    }

    @Test
    fun `a Signal Lost banner shows even with the overlay hidden, and goes when the signal is back`() = runBlocking {
        val link = connect()
        link.send(HubMessage.StateSync(overlay = OverlayPlacement(OverlaySide.Right, visible = false)))
        awaitOverlayStatus(link, OverlayStatus(permissionGranted = true, OverlaySide.Right, visible = false))

        link.send(HubMessage.OverlayFrame(bikeLost = true, banner = "Bike Signal Lost"))
        awaitBanner(OverlayBanner("Bike Signal Lost", lost = true))
        assertEquals(TelemetryOverlay.Hidden, companion.overlay.value)

        link.send(HubMessage.OverlayFrame(banner = "Bike back"))
        awaitBanner(OverlayBanner("Bike back", lost = false))
        link.send(HubMessage.OverlayFrame())
        awaitBanner(null)
    }

    @Test
    fun `the banner is gone once the phone is disconnected, and when the ride ends`() = runBlocking {
        companion = TvCompanion(player, { overlayPermission }, dimAfter = 300.milliseconds, hideAfter = 30.seconds)
        val link = connect()
        link.send(HubMessage.StateSync(frame = HubMessage.OverlayFrame(bikeLost = true, banner = "Bike Signal Lost")))
        awaitBanner(OverlayBanner("Bike Signal Lost", lost = true))

        awaitBanner(null)
        link.send(HubMessage.OverlayFrame(bikeLost = true, banner = "Bike Signal Lost"))
        awaitBanner(OverlayBanner("Bike Signal Lost", lost = true))
        link.send(HubMessage.RideEnded)

        awaitBanner(null)
    }

    @Test
    fun `a paused ride shows paused on the overlay`() = runBlocking {
        val link = connect()
        link.send(HubMessage.StateSync())

        link.send(HubMessage.OverlayFrame(paused = true))

        awaitOverlay(showing(HubMessage.OverlayFrame(paused = true)))
    }

    @Test
    fun `a Ride Hub joining a ride in progress shows its current frame at once`() = runBlocking {
        val link = connect()
        val frame = HubMessage.OverlayFrame(watts = 143, elapsedSeconds = 600, paused = true)

        link.send(HubMessage.StateSync(steps = steps, overlay = OverlayPlacement(OverlaySide.Bottom, visible = true), frame = frame))

        awaitOverlay(TelemetryOverlay.Showing(OverlaySide.Bottom, steps, frame))
    }

    @Test
    fun `each video's title, channel, position and length go to the Ride Hub as it starts, never the blank session between videos`() = runBlocking {
        companion = TvCompanion(player, { overlayPermission }, pollEvery = 20.milliseconds, nowPlayingEvery = 30.seconds)
        val link = connect()
        link.send(HubMessage.StateSync(playlistId = "PLride"))
        awaitStatus(link, PlaylistStatus.Opened)

        player.queue(FakeVideo("Rook endgames", "Chess Club ", durationSeconds = 1500))
        awaitNowPlaying(link, TvMessage.NowPlaying("Rook endgames", "Chess Club ", positionSeconds = 0, durationSeconds = 1500))
        player.noSession()
        delay(100)
        player.blankSession()
        delay(100)
        assertEquals("Rook endgames", link.nowPlaying.replayCache.lastOrNull()?.title)
        player.startVideo(FakeVideo("Opening traps", "Chess Club", durationSeconds = 720), fromSecond = 200)

        awaitNowPlaying(link, TvMessage.NowPlaying("Opening traps", "Chess Club", positionSeconds = 200, durationSeconds = 720))
    }

    @Test
    fun `between video changes the position goes to the Ride Hub every few polls, and a live stream's DVR window as its length`() = runBlocking {
        companion = TvCompanion(player, { overlayPermission }, pollEvery = 20.milliseconds, nowPlayingEvery = 200.milliseconds)
        val link = connect()
        link.send(HubMessage.StateSync(playlistId = "PLride"))
        player.queue(FakeVideo("Watch BBC News", "BBC News", durationSeconds = 14 * 3600))
        awaitNowPlaying(link, TvMessage.NowPlaying("Watch BBC News", "BBC News", positionSeconds = 0, durationSeconds = 14 * 3600))

        player.seekTo(13 * 3600)

        awaitNowPlaying(link, TvMessage.NowPlaying("Watch BBC News", "BBC News", positionSeconds = 13 * 3600, durationSeconds = 14 * 3600))
    }

    @Test
    fun `skip, pause and resume from the Ride Hub reach YouTube's session`() = runBlocking {
        companion = TvCompanion(player, { overlayPermission }, pollEvery = 20.milliseconds)
        val link = connect()
        link.send(HubMessage.StateSync(playlistId = "PLride"))
        player.queue(FakeVideo("Rook endgames", "Chess Club", 1500), FakeVideo("Opening traps", "Chess Club", 720))
        awaitNowPlaying(link, TvMessage.NowPlaying("Rook endgames", "Chess Club", 0, 1500))

        link.send(HubMessage.SkipVideo)
        awaitNowPlaying(link, TvMessage.NowPlaying("Opening traps", "Chess Club", 0, 720))
        link.send(HubMessage.PauseVideo)
        link.send(HubMessage.ResumeVideo)

        withTimeout(5.seconds) { while (player.controls.size < 3) delay(10) }
        assertEquals(listOf("skip", "pause", "play"), player.controls)
        assertEquals(true, player.playing)
    }

    @Test
    fun `where a video got to goes to the Ride Hub before the next video, so its end isn't lost between reports`() = runBlocking {
        companion = TvCompanion(player, { overlayPermission }, pollEvery = 20.milliseconds, nowPlayingEvery = 30.seconds)
        val link = connect()
        link.send(HubMessage.StateSync(playlistId = "PLride"))
        val heard = mutableListOf<TvMessage.NowPlaying>()
        val listening = launch { link.nowPlaying.collect { heard += it } }
        player.queue(FakeVideo("Rook endgames", "Chess Club", durationSeconds = 600))
        awaitNowPlaying(link, TvMessage.NowPlaying("Rook endgames", "Chess Club", positionSeconds = 0, durationSeconds = 600))

        player.seekTo(595)
        delay(100)
        player.startVideo(FakeVideo("Opening traps", "Chess Club", durationSeconds = 720))
        withTimeout(5.seconds) { while (heard.size < 3) delay(10) }
        listening.cancel()

        assertEquals(
            listOf(
                TvMessage.NowPlaying("Rook endgames", "Chess Club", 0, 600),
                TvMessage.NowPlaying("Rook endgames", "Chess Club", 595, 600),
                TvMessage.NowPlaying("Opening traps", "Chess Club", 0, 720),
            ),
            heard,
        )
    }

    @Test
    fun `a pause lost while YouTube recreates its session still pauses the next video`() = runBlocking {
        companion = TvCompanion(player, { overlayPermission }, pollEvery = 20.milliseconds)
        val link = connect()
        link.send(HubMessage.StateSync(playlistId = "PLride"))
        player.queue(FakeVideo("Rook endgames", "Chess Club", 1500))
        awaitNowPlaying(link, TvMessage.NowPlaying("Rook endgames", "Chess Club", 0, 1500))

        player.noSession()
        link.send(HubMessage.PauseVideo)
        withTimeout(5.seconds) { while ("pause" !in player.controls) delay(10) }
        player.startVideo(FakeVideo("Opening traps", "Chess Club", 720))

        withTimeout(5.seconds) { while (player.playing) delay(10) }
    }

    @Test
    fun `nothing is read from YouTube's session once the ride has ended`() = runBlocking {
        companion = TvCompanion(player, { overlayPermission }, pollEvery = 20.milliseconds, nowPlayingEvery = 30.seconds)
        val link = connect()
        link.send(HubMessage.StateSync(playlistId = "PLride"))
        player.queue(FakeVideo("Rook endgames", "Chess Club", 1500))
        awaitNowPlaying(link, TvMessage.NowPlaying("Rook endgames", "Chess Club", 0, 1500))
        link.send(HubMessage.RideEnded)
        awaitOverlay(TelemetryOverlay.Hidden)

        player.startVideo(FakeVideo("Opening traps", "Chess Club", 720))
        delay(200)

        assertEquals("Rook endgames", link.nowPlaying.replayCache.lastOrNull()?.title)
    }

    private val steps = listOf(
        OverlayStep(0, 480, WattRange(80, 95), colorArgb = 0xFF3B7DD8.toInt()),
        OverlayStep(480, 2400, WattRange(133, 147), colorArgb = 0xFFF2C14E.toInt()),
    )

    private fun showing(
        frame: HubMessage.OverlayFrame = HubMessage.OverlayFrame(),
        side: OverlaySide = OverlaySide.Right,
        disconnected: Boolean = false,
    ) = TelemetryOverlay.Showing(side, steps = emptyList(), frame = frame, disconnected = disconnected)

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

    private suspend fun awaitNowPlaying(link: LinkSession, expected: TvMessage.NowPlaying) {
        withTimeout(5.seconds) { link.nowPlaying.first { it == expected } }
    }

    private suspend fun awaitBanner(expected: OverlayBanner?) {
        withTimeout(5.seconds) { companion.banner.first { it == expected } }
    }

    private suspend fun awaitOverlay(expected: TelemetryOverlay) {
        withTimeout(5.seconds) { companion.overlay.first { it == expected } }
    }
}
