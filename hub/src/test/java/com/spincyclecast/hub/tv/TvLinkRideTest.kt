package com.spincyclecast.hub.tv

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.spincyclecast.hub.RideHub
import com.spincyclecast.hub.RideHubState
import com.spincyclecast.hub.queue.RidePlaylist
import com.spincyclecast.hub.queue.RidePlaylists
import com.spincyclecast.hub.queue.toQueuedVideo
import com.spincyclecast.hub.queue.toVideo
import com.spincyclecast.hub.ride.RidePlan
import com.spincyclecast.hub.storage.RideHubDatabase
import com.spincyclecast.hub.telemetry.MonotonicClock
import com.spincyclecast.hub.telemetry.SimulatedTelemetrySource
import com.spincyclecast.hub.telemetry.simulatedRide
import com.spincyclecast.hub.youtube.FakeYouTubeGateway
import com.spincyclecast.hub.youtube.YouTubeGateway
import com.spincyclecast.shared.HubMessage
import com.spincyclecast.shared.LinkProtocol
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

    private val database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), RideHubDatabase::class.java)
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
        ridePlaylists = RidePlaylists(gatedYouTube, region = null),
    )

    private val received = MutableStateFlow<List<HubMessage>>(emptyList())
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
        val link = TvLink(TvFinder { flowOf(tv) })
        scope.launch { link.follow(rideHub.state) }

        rideHub.startRide(RidePlan.FreeRide, scope)
        await { HubMessage.OverlayFrame(watts = 150) in it }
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
        val link = TvLink(TvFinder { flowOf(tv) })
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
        val link = TvLink(TvFinder { flowOf(tv) })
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
        val link = TvLink(TvFinder { found })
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
        val link = TvLink(TvFinder { flowOf(null) })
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
        val link = TvLink(TvFinder { flowOf(tv) })
        scope.launch { link.follow(rideHub.state) }

        rideHub.startRide(RidePlan.FreeRide, scope)
        withTimeout(5.seconds) { link.status.first { it == TvStatus.UpdateNeeded } }
        val ride = assertIs<RideHubState.Riding>(rideHub.state.value).ride
        withTimeout(5.seconds) { ride.recorder.secondsRidden.first { it >= 2 } }

        assertEquals(emptyList(), received.value)
        rideHub.endRide()
    }

    /**
     * The TV Companion's end of the link, listening on localhost, answering
     * each playlist with [status]; returns where to find it.
     */
    private suspend fun tvCompanion(
        protocolVersion: Int = LinkProtocol.VERSION,
        status: PlaylistStatus = PlaylistStatus.Opened,
    ): TvAddress {
        lateinit var server: LinkServer
        server = LinkServer(
            onMessage = { message ->
                received.value += message
                if (message is HubMessage.RideStarted || message is HubMessage.OpenPlaylist) server.send(TvMessage.Status(status))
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
