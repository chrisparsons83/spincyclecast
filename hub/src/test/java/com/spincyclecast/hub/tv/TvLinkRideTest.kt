package com.spincyclecast.hub.tv

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.spincyclecast.hub.RideHub
import com.spincyclecast.hub.RideHubState
import com.spincyclecast.hub.queue.RidePlaylist
import com.spincyclecast.hub.queue.RidePlaylists
import com.spincyclecast.hub.queue.toQueuedVideo
import com.spincyclecast.hub.queue.toVideo
import com.spincyclecast.hub.ride.RidePlan
import com.spincyclecast.hub.settings.MemoryRiderSettings
import com.spincyclecast.hub.stepNameRes
import com.spincyclecast.hub.storage.RideHubDatabase
import com.spincyclecast.hub.storage.WorkoutFamily
import com.spincyclecast.hub.telemetry.MonotonicClock
import com.spincyclecast.hub.telemetry.SimulatedTelemetrySource
import com.spincyclecast.hub.telemetry.simulatedRide
import com.spincyclecast.hub.youtube.FakeYouTubeGateway
import com.spincyclecast.hub.youtube.YouTubeGateway
import com.spincyclecast.shared.HubMessage
import com.spincyclecast.shared.LinkProtocol
import com.spincyclecast.shared.OverlayPlacement
import com.spincyclecast.shared.OverlaySide
import com.spincyclecast.shared.OverlayStatus
import com.spincyclecast.shared.PlaylistStatus
import com.spincyclecast.shared.TvMessage
import com.spincyclecast.shared.link.LinkServer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Clock
import java.time.Instant
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.nanoseconds
import kotlin.time.Duration.Companion.seconds

/**
 * Rides on the Ride Hub with the TV Companion's real end of the link listening,
 * so what is checked is what crossed the link. The link runs on real sockets,
 * so these rides run in real time, for a second or two each.
 */
@RunWith(RobolectricTestRunner::class)
class TvLinkRideTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val database = Room.inMemoryDatabaseBuilder(context, RideHubDatabase::class.java)
        .build()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val clock = MonotonicClock { System.nanoTime().nanoseconds }
    private val script = simulatedRide { segment(10.minutes, watts = 150, cadenceRpm = 85.0, resistance = 30) }
    private val youTube = FakeYouTubeGateway()
    private val chess = youTube.addChannel("chess", "Chess Club")
    private val opening = youTube.upload(chess, "opening", Instant.parse("2026-11-20T12:00:00Z")).toVideo().toQueuedVideo()

    /** Holds the playlist's writing until completed, so it lands after the TV Companion has the ride. */
    private var playlistWrite = CompletableDeferred(Unit)
    private val gatedYouTube = object : YouTubeGateway by youTube {
        override suspend fun createPrivatePlaylist(title: String): String {
            playlistWrite.await()
            return youTube.createPrivatePlaylist(title)
        }
    }
    private val rideHub = RideHub(
        { SimulatedTelemetrySource(script, clock) }, clock, Clock.systemUTC(), database.rides(), scope,
        steadyWatts = { 200 },
        ridePlaylists = RidePlaylists(gatedYouTube, region = null),
    )

    private val settings = MemoryRiderSettings()
    private val received = MutableStateFlow<List<HubMessage>>(emptyList())

    /** Whether the TV Companions these tests start have the overlay permission. */
    private var tvOverlayPermission = true
    private val servers = mutableListOf<LinkServer>()

    @AfterTest
    fun stop() {
        scope.cancel()
        servers.forEach(LinkServer::stop)
        database.close()
    }

    @Test
    fun `the ride start, a frame a second with the live watts and the ride end reach the TV Companion`() = runBlocking {
        val tv = tvCompanion()
        val link = tvLink(TvFinder { flowOf(tv) })
        scope.launch { link.follow(rideHub.state) }

        rideHub.startRide(RidePlan.FreeRide, scope)
        await { messages -> messages.any { it is HubMessage.OverlayFrame && it.watts == 150 } }
        assertEquals(TvStatus.Connected, link.status.value)
        rideHub.endRide()
        await { it.lastOrNull() == HubMessage.RideEnded }

        val messages = received.value
        assertEquals(HubMessage.RideStarted(playlistId = null), messages.first())
        assertTrue(messages.drop(1).dropLast(1).all { it is HubMessage.OverlayFrame }, "frames between start and end: $messages")
    }

    @Test
    fun `the TV Companion is told the ride's playlist and its status shows on the Ride Hub`() = runBlocking<Unit> {
        val tv = tvCompanion(status = PlaylistStatus.Opened)
        val link = tvLink(TvFinder { flowOf(tv) })
        scope.launch { link.follow(rideHub.state) }

        rideHub.startRide(RidePlan.FreeRide, scope, queue = listOf(opening))
        await { messages -> messages.any { it.opens() == "PLride1" } }
        withTimeout(5.seconds) { link.playlistStatus.first { it == PlaylistStatus.Opened } }
        rideHub.endRide()

        withTimeout(5.seconds) { link.playlistStatus.first { it == null } }
    }

    @Test
    fun `a playlist written after the TV Companion has the ride is sent when it is ready`() = runBlocking {
        playlistWrite = CompletableDeferred()
        val tv = tvCompanion()
        val link = tvLink(TvFinder { flowOf(tv) })
        scope.launch { link.follow(rideHub.state) }

        rideHub.startRide(RidePlan.FreeRide, scope, queue = listOf(opening))
        await { HubMessage.RideStarted(playlistId = null) in it }
        playlistWrite.complete(Unit)

        await { HubMessage.OpenPlaylist("PLride1") in it }
        rideHub.endRide()
    }

    @Test
    fun `a TV Companion found late is told the playlist with the ride start`() = runBlocking {
        val found = MutableStateFlow<TvAddress?>(null)
        val link = tvLink(TvFinder { found })
        scope.launch { link.follow(rideHub.state) }

        rideHub.startRide(RidePlan.FreeRide, scope, queue = listOf(opening))
        val riding = assertIs<RideHubState.Riding>(rideHub.state.value)
        withTimeout(5.seconds) { riding.playlist.first { it is RidePlaylist.Ready } }
        found.value = tvCompanion()

        await { it.firstOrNull() == HubMessage.RideStarted(playlistId = "PLride1") }
        rideHub.endRide()
    }

    @Test
    fun `with no TV Companion found the chip says so and the ride records without waiting`() = runBlocking {
        val link = tvLink(TvFinder { flowOf(null) })
        scope.launch { link.follow(rideHub.state) }

        rideHub.startRide(RidePlan.FreeRide, scope)
        val ride = assertIs<RideHubState.Riding>(rideHub.state.value).ride
        withTimeout(5.seconds) { ride.recorder.secondsRidden.first { it >= 1 } }

        assertEquals(TvStatus.NotFound, link.status.value)
        rideHub.endRide()
    }

    @Test
    fun `a TV Companion on another protocol version is asked to update and the ride runs on the Ride Screen only`() = runBlocking {
        val tv = tvCompanion(protocolVersion = LinkProtocol.VERSION + 1)
        val link = tvLink(TvFinder { flowOf(tv) })
        scope.launch { link.follow(rideHub.state) }

        rideHub.startRide(RidePlan.FreeRide, scope)
        withTimeout(5.seconds) { link.status.first { it == TvStatus.UpdateNeeded } }
        val ride = assertIs<RideHubState.Riding>(rideHub.state.value).ride
        withTimeout(5.seconds) { ride.recorder.secondsRidden.first { it >= 2 } }

        assertEquals(emptyList(), received.value)
        rideHub.endRide()
    }

    @Test
    fun `ride start sends the Workout's steps and docks the overlay to the side last used`() = runBlocking {
        settings.setLastOverlaySide(OverlaySide.Left)
        val tv = tvCompanion()
        val link = tvLink(TvFinder { flowOf(tv) })
        scope.launch { link.follow(rideHub.state) }

        rideHub.startRide(RidePlan.Workout(WorkoutFamily.Endurance, lengthMinutes = 30, nudgeWatts = 0, shape = null), scope)

        await { it.firstOrNull() is HubMessage.RideStarted }
        val started = received.value.first() as HubMessage.RideStarted
        assertEquals(OverlayPlacement(OverlaySide.Left, visible = true), started.overlay)
        assertEquals(listOf(0, 120, 240, 360, 1500), started.steps.map { it.startSecond })
        assertEquals(1800, started.steps.last().endSecond)
        await { messages -> messages.any { it is HubMessage.OverlayFrame && it.step?.name == "Warm-up 1/3" } }
        rideHub.endRide()
    }

    @Test
    fun `the overlay pad docks the overlay to each side, and the Ride Screen shows the side the TV reports`() = runBlocking {
        val tv = tvCompanion()
        val link = tvLink(TvFinder { flowOf(tv) })
        scope.launch { link.follow(rideHub.state) }
        rideHub.startRide(RidePlan.FreeRide, scope)
        awaitTvStatus(link)

        for (side in listOf(OverlaySide.Top, OverlaySide.Left, OverlaySide.Bottom)) {
            link.dock(side)
            await { HubMessage.PlaceOverlay(OverlayPlacement(side, visible = true)) in it }
            awaitOverlay(link, TvOverlay(side, visible = true))
        }
        rideHub.endRide()
    }

    @Test
    fun `the next ride starts on the side the overlay was last docked to`() = runBlocking {
        val tv = tvCompanion()
        val link = tvLink(TvFinder { flowOf(tv) })
        scope.launch { link.follow(rideHub.state) }
        rideHub.startRide(RidePlan.FreeRide, scope)
        awaitTvStatus(link)
        link.dock(OverlaySide.Top)
        link.toggleOverlay()
        awaitOverlay(link, TvOverlay(OverlaySide.Top, visible = false))
        rideHub.endRide()
        withTimeout(5.seconds) { rideHub.state.first { it is RideHubState.Ended } }
        rideHub.done()
        received.value = emptyList()

        rideHub.startRide(RidePlan.FreeRide, scope)

        // The first ride's end may still be arriving.
        await { messages -> messages.any { it is HubMessage.RideStarted } }
        assertEquals(
            OverlayPlacement(OverlaySide.Top, visible = true),
            received.value.filterIsInstance<HubMessage.RideStarted>().single().overlay,
            "on the side last used, and showing again",
        )
        assertEquals(OverlaySide.Top, settings.lastOverlaySide.value)
        rideHub.endRide()
    }

    @Test
    fun `the centre of the pad hides the overlay and shows it again`() = runBlocking {
        val tv = tvCompanion()
        val link = tvLink(TvFinder { flowOf(tv) })
        scope.launch { link.follow(rideHub.state) }
        rideHub.startRide(RidePlan.FreeRide, scope)
        awaitTvStatus(link)

        link.toggleOverlay()
        await { HubMessage.PlaceOverlay(OverlayPlacement(OverlaySide.Right, visible = false)) in it }
        awaitOverlay(link, TvOverlay(OverlaySide.Right, visible = false))
        link.toggleOverlay()

        await { it.lastOrNull { m -> m is HubMessage.PlaceOverlay } == HubMessage.PlaceOverlay(OverlayPlacement(OverlaySide.Right, visible = true)) }
        awaitOverlay(link, TvOverlay(OverlaySide.Right, visible = true))
        rideHub.endRide()
    }

    @Test
    fun `a TV without the overlay permission shows the overlay hidden with the toggle greyed out`() = runBlocking {
        tvOverlayPermission = false
        val tv = tvCompanion()
        val link = tvLink(TvFinder { flowOf(tv) })
        scope.launch { link.follow(rideHub.state) }

        rideHub.startRide(RidePlan.FreeRide, scope)

        awaitOverlay(link, TvOverlay(OverlaySide.Right, visible = false, permissionMissing = true))
        rideHub.endRide()
    }

    private fun tvLink(finder: TvFinder) = TvLink(finder, settings, stepName = { context.getString(stepNameRes(it)) })

    /** Waits for the TV Companion to have the ride and say what it shows. */
    private suspend fun awaitTvStatus(link: TvLink) {
        withTimeout(5.seconds) { link.playlistStatus.first { it != null } }
    }

    private suspend fun awaitOverlay(link: TvLink, expected: TvOverlay) {
        withTimeout(5.seconds) { link.overlay.first { it == expected } }
    }

    /**
     * The TV Companion's end of the link, listening on localhost, answering
     * each playlist with [status] and each placement of the overlay with
     * what it shows; returns where to find it.
     */
    private suspend fun tvCompanion(
        protocolVersion: Int = LinkProtocol.VERSION,
        status: PlaylistStatus = PlaylistStatus.Opened,
    ): TvAddress {
        lateinit var server: LinkServer
        var placement = OverlayPlacement()
        val permission = tvOverlayPermission
        suspend fun report() {
            server.send(TvMessage.Status(status, OverlayStatus(permission, placement.side, placement.visible && permission)))
        }
        server = LinkServer(
            onMessage = { message ->
                received.value += message
                when (message) {
                    is HubMessage.RideStarted -> {
                        placement = message.overlay
                        report()
                    }
                    is HubMessage.PlaceOverlay -> {
                        placement = message.overlay
                        report()
                    }
                    is HubMessage.OpenPlaylist -> report()
                    else -> Unit
                }
            },
            protocolVersion = protocolVersion,
        )
        servers += server
        return TvAddress("127.0.0.1", server.start())
    }

    /** The playlist [this] tells the TV Companion to open, if any. */
    private fun HubMessage.opens(): String? = when (this) {
        is HubMessage.RideStarted -> playlistId
        is HubMessage.OpenPlaylist -> playlistId
        else -> null
    }

    private suspend fun await(condition: (List<HubMessage>) -> Boolean) {
        withTimeout(5.seconds) { received.first(condition) }
    }
}
