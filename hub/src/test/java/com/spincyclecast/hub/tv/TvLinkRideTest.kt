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
import com.spincyclecast.hub.signalBannerText
import com.spincyclecast.hub.stepNameRes
import com.spincyclecast.hub.storage.RideHubDatabase
import com.spincyclecast.hub.storage.WatchProgress
import com.spincyclecast.hub.storage.WorkoutFamily
import com.spincyclecast.hub.telemetry.MonotonicClock
import com.spincyclecast.hub.telemetry.SimulatedTelemetrySource
import com.spincyclecast.hub.telemetry.simulatedRide
import com.spincyclecast.hub.youtube.Broadcast
import com.spincyclecast.hub.youtube.FakeYouTubeGateway
import com.spincyclecast.hub.youtube.YouTubeGateway
import com.spincyclecast.hub.youtube.YouTubeSignInNeeded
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
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Clock
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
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
    private var script = simulatedRide { segment(10.minutes, watts = 150, cadenceRpm = 85.0, resistance = 30) }
    private val youTube = FakeYouTubeGateway()
    private val chess = youTube.addChannel("chess", "Chess Club")
    private val opening = youTube.upload(chess, "opening", Instant.parse("2026-11-20T12:00:00Z")).toVideo().toQueuedVideo()
    private val rookEndgames = youTube.upload(
        chess, "rook", Instant.parse("2026-11-21T12:00:00Z"), durationSeconds = 1500, title = "Rook endgames",
    ).toVideo().toQueuedVideo()
    private val news = youTube.addChannel("news", "BBC News")
    private val liveNews = youTube.upload(news, "bbc", Instant.parse("2026-11-22T12:00:00Z"), title = "Watch BBC News", broadcast = Broadcast.Live)
        .toVideo().toQueuedVideo()
    private val lofi = youTube.addChannel("lofi", "Lofi Girl")
    private val fallbackStream = youTube.upload(lofi, "lofi", Instant.parse("2026-11-22T12:00:00Z"), title = "lofi radio", broadcast = Broadcast.Live)
        .toVideo().toQueuedVideo().copy(fallbackChannel = true)
    private val watchProgress = database.watchProgress()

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
        watchProgress = watchProgress,
    )

    private val settings = MemoryRiderSettings()
    private val received = MutableStateFlow<List<HubMessage>>(emptyList())

    /** Whether the TV Companions these tests start have the overlay permission. */
    private var tvOverlayPermission = true
    private val servers = mutableListOf<LinkServer>()

    @AfterTest
    fun stop() {
        // Joined, not just cancelled: a ride's end write still running when the database closes throws on a worker thread and fails whichever test runs next.
        runBlocking { scope.coroutineContext.job.cancelAndJoin() }
        servers.forEach(LinkServer::stop)
        database.close()
    }

    @Test
    fun `the state sync, a frame a second with the live watts and the ride end reach the TV Companion`() = runBlocking {
        val tv = tvCompanion()
        val link = tvLink(TvFinder { flowOf(tv) })
        scope.launch { link.follow(rideHub.state) }

        rideHub.startRide(RidePlan.FreeRide, scope)
        await { messages -> messages.any { it is HubMessage.OverlayFrame && it.watts == 150 } }
        assertEquals(TvStatus.Connected, link.status.value)
        rideHub.endRide()
        await { it.lastOrNull() == HubMessage.RideEnded }

        val messages = received.value
        assertEquals(null, assertIs<HubMessage.StateSync>(messages.first()).playlistId)
        assertTrue(messages.drop(1).dropLast(1).all { it is HubMessage.OverlayFrame }, "frames between start and end: $messages")
    }

    @Test
    fun `the TV Companion is told the ride's playlist and its status shows on the Ride Hub`() = runBlocking<Unit> {
        val tv = tvCompanion(status = PlaylistStatus.Opened)
        val link = tvLink(TvFinder { flowOf(tv) })
        scope.launch { link.follow(rideHub.state) }

        rideHub.startRide(RidePlan.FreeRide, scope, queue = listOf(opening))
        await { messages -> messages.any { it.opens() == "PLride1" } }
        withTimeout(WAIT) { link.playlistStatus.first { it == PlaylistStatus.Opened } }
        rideHub.endRide()

        withTimeout(WAIT) { link.playlistStatus.first { it == null } }
    }

    @Test
    fun `a playlist written after the TV Companion has the ride is sent when it is ready`() = runBlocking {
        playlistWrite = CompletableDeferred()
        val tv = tvCompanion()
        val link = tvLink(TvFinder { flowOf(tv) })
        scope.launch { link.follow(rideHub.state) }

        rideHub.startRide(RidePlan.FreeRide, scope, queue = listOf(opening))
        await { messages -> messages.any { it is HubMessage.StateSync && it.playlistId == null } }
        playlistWrite.complete(Unit)

        await { HubMessage.OpenPlaylist("PLride1") in it }
        rideHub.endRide()
    }

    @Test
    fun `a playlist written by Try again is sent to the TV Companion`() = runBlocking {
        youTube.addsFailWith = YouTubeSignInNeeded()
        val tv = tvCompanion()
        val link = tvLink(TvFinder { flowOf(tv) })
        scope.launch { link.follow(rideHub.state) }

        rideHub.startRide(RidePlan.FreeRide, scope, queue = listOf(opening))
        val riding = assertIs<RideHubState.Riding>(rideHub.state.value)
        await { messages -> messages.any { it is HubMessage.StateSync } }
        withTimeout(WAIT) { riding.playlist.first { it is RidePlaylist.Failed } }
        assertTrue(received.value.none { it.opens() != null }, "nothing to open yet: ${received.value}")
        youTube.addsFailWith = null
        rideHub.retryPlaylist()

        await { HubMessage.OpenPlaylist("PLride1") in it }
        rideHub.endRide()
    }

    @Test
    fun `a TV Companion found late is told the playlist with the state sync`() = runBlocking {
        val found = MutableStateFlow<TvAddress?>(null)
        val link = tvLink(TvFinder { found })
        scope.launch { link.follow(rideHub.state) }

        rideHub.startRide(RidePlan.FreeRide, scope, queue = listOf(opening))
        val riding = assertIs<RideHubState.Riding>(rideHub.state.value)
        withTimeout(WAIT) { riding.playlist.first { it is RidePlaylist.Ready } }
        found.value = tvCompanion()

        await { messages -> (messages.firstOrNull() as? HubMessage.StateSync)?.playlistId == "PLride1" }
        rideHub.endRide()
    }

    @Test
    fun `with no TV Companion found the chip says so and the ride records without waiting`() = runBlocking {
        val link = tvLink(TvFinder { flowOf(null) })
        scope.launch { link.follow(rideHub.state) }

        rideHub.startRide(RidePlan.FreeRide, scope)
        val ride = assertIs<RideHubState.Riding>(rideHub.state.value).ride
        withTimeout(WAIT) { ride.recorder.secondsRidden.first { it >= 1 } }

        assertEquals(TvStatus.NotFound, link.status.value)
        rideHub.endRide()
    }

    @Test
    fun `a TV Companion on another protocol version is asked to update and the ride runs on the Ride Screen only`() = runBlocking {
        val tv = tvCompanion(protocolVersion = LinkProtocol.VERSION + 1)
        val link = tvLink(TvFinder { flowOf(tv) })
        scope.launch { link.follow(rideHub.state) }

        rideHub.startRide(RidePlan.FreeRide, scope)
        withTimeout(WAIT) { link.status.first { it == TvStatus.UpdateNeeded } }
        val ride = assertIs<RideHubState.Riding>(rideHub.state.value).ride
        withTimeout(WAIT) { ride.recorder.secondsRidden.first { it >= 2 } }

        assertEquals(emptyList(), received.value)
        rideHub.endRide()
    }

    @Test
    fun `the state sync carries the Workout's steps and docks the overlay to the side last used`() = runBlocking {
        settings.setLastOverlaySide(OverlaySide.Left)
        val tv = tvCompanion()
        val link = tvLink(TvFinder { flowOf(tv) })
        scope.launch { link.follow(rideHub.state) }

        rideHub.startRide(RidePlan.Workout(WorkoutFamily.Endurance, lengthMinutes = 30, nudgeWatts = 0, shape = null), scope)

        await { it.firstOrNull() is HubMessage.StateSync }
        val started = received.value.first() as HubMessage.StateSync
        assertEquals(OverlayPlacement(OverlaySide.Left, visible = true), started.overlay)
        assertEquals(listOf(0, 120, 1680), started.steps.map { it.startSecond })
        assertEquals(1800, started.steps.last().endSecond)
        await { messages -> messages.any { it is HubMessage.OverlayFrame && it.step?.name == "Warm-up" } }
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
        withTimeout(WAIT) { rideHub.state.first { it is RideHubState.Ended } }
        rideHub.done()
        received.value = emptyList()

        rideHub.startRide(RidePlan.FreeRide, scope)

        // The first ride's end may still be arriving.
        await { messages -> messages.any { it is HubMessage.StateSync } }
        assertEquals(
            OverlayPlacement(OverlaySide.Top, visible = true),
            received.value.filterIsInstance<HubMessage.StateSync>().single().overlay,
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

    @Test
    fun `a link that drops is rejoined with a full state sync, without replaying the seconds missed`() = runBlocking {
        val tv = tvCompanion()
        val link = tvLink(TvFinder { flowOf(tv) })
        scope.launch { link.follow(rideHub.state) }
        rideHub.startRide(RidePlan.Workout(WorkoutFamily.Endurance, lengthMinutes = 30, nudgeWatts = 0, shape = null), scope)
        awaitTvStatus(link)
        link.dock(OverlaySide.Top)
        await { HubMessage.PlaceOverlay(OverlayPlacement(OverlaySide.Top, visible = true)) in it }
        rideHub.pause()
        await { messages -> messages.any { it is HubMessage.OverlayFrame && it.paused } }
        val ridden = (assertIs<RideHubState.Riding>(rideHub.state.value).ride).recorder.secondsRidden.value

        dropTv(tv)
        tvCompanion(port = tv.port)

        await { it.firstOrNull() is HubMessage.StateSync }
        val sync = received.value.first() as HubMessage.StateSync
        assertEquals(OverlayPlacement(OverlaySide.Top, visible = true), sync.overlay)
        assertEquals(listOf(0, 120, 1680), sync.steps.map { it.startSecond })
        assertTrue(sync.frame.paused, "the sync carries the ride's status: $sync")
        assertEquals(ridden, sync.frame.elapsedSeconds)
        assertEquals(TvStatus.Connected, link.status.value)
        await { messages -> messages.size >= 4 }
        val afterSync = received.value.drop(1)
        assertTrue(HubMessage.PauseVideo in afterSync, "the rejoined TV pauses the video with the ride: $afterSync")
        assertTrue(afterSync.all { it is HubMessage.OverlayFrame || it == HubMessage.PauseVideo }, "no replay after the sync: $afterSync")
        rideHub.endRide()
    }

    @Test
    fun `the Ride Hub keeps retrying a TV Companion that isn't there until it comes back`() = runBlocking {
        val tv = tvCompanion()
        dropTv(tv)
        val link = tvLink(TvFinder { flowOf(tv) })
        scope.launch { link.follow(rideHub.state) }
        rideHub.startRide(RidePlan.FreeRide, scope)
        val ride = assertIs<RideHubState.Riding>(rideHub.state.value).ride
        withTimeout(WAIT) { ride.recorder.secondsRidden.first { it >= 2 } }
        assertEquals(TvStatus.NotFound, link.status.value)
        assertEquals(emptyList(), received.value)

        tvCompanion(port = tv.port)

        await { it.firstOrNull() is HubMessage.StateSync }
        assertEquals(TvStatus.Connected, link.status.value)
        rideHub.endRide()
    }

    @Test
    fun `the Ride Hub backs off while the TV Companion stays away, one more failure at each retry`() = runBlocking {
        val tv = tvCompanion()
        dropTv(tv)
        val attempts = CopyOnWriteArrayList<Int>()
        val link = tvLink(TvFinder { flowOf(tv) }) { attempt ->
            attempts += attempt
            50.milliseconds
        }
        scope.launch { link.follow(rideHub.state) }

        rideHub.startRide(RidePlan.FreeRide, scope)

        withTimeout(WAIT) { while (attempts.size < 4) delay(20.milliseconds) }
        assertEquals(listOf(0, 1, 2, 3), attempts.take(4))
        rideHub.endRide()
    }

    @Test
    fun `a TV Companion that accepts the link and drops it again keeps being backed off from`() = runBlocking {
        val tv = tvCompanion()
        val attempts = CopyOnWriteArrayList<Int>()
        val link = tvLink(TvFinder { flowOf(tv) }) { attempt ->
            attempts += attempt
            50.milliseconds
        }
        scope.launch { link.follow(rideHub.state) }
        rideHub.startRide(RidePlan.FreeRide, scope)
        await { it.firstOrNull() is HubMessage.StateSync }
        dropTv(tv)
        withTimeout(WAIT) { while (attempts.size < 2) delay(20.milliseconds) }
        tvCompanion(port = tv.port)
        await { it.firstOrNull() is HubMessage.StateSync }
        val before = attempts.size

        dropTv(tv)

        withTimeout(WAIT) { while (attempts.size <= before) delay(20.milliseconds) }
        val seen = attempts.toList()
        assertEquals(seen.sorted().distinct(), seen, "each retry backs off further, even after a link was made: $seen")
        rideHub.endRide()
    }

    @Test
    fun `a TV Companion found mid-ride joins late with the ride as it stands`() = runBlocking {
        val found = MutableStateFlow<TvAddress?>(null)
        val link = tvLink(TvFinder { found })
        scope.launch { link.follow(rideHub.state) }
        rideHub.startRide(RidePlan.Workout(WorkoutFamily.Endurance, lengthMinutes = 30, nudgeWatts = 0, shape = null), scope)
        val ride = assertIs<RideHubState.Riding>(rideHub.state.value).ride
        withTimeout(WAIT) { ride.recorder.secondsRidden.first { it >= 2 } }
        link.dock(OverlaySide.Left)

        found.value = tvCompanion()

        await { it.firstOrNull() is HubMessage.StateSync }
        val sync = received.value.first() as HubMessage.StateSync
        assertEquals(OverlayPlacement(OverlaySide.Left, visible = true), sync.overlay)
        assertEquals(3, sync.steps.size)
        assertTrue(sync.frame.elapsedSeconds >= 2, "the current frame, not the first second: $sync")
        assertEquals(150, sync.frame.watts)
        assertEquals(List(minOf(sync.frame.elapsedSeconds, 30)) { 150 }, sync.frame.recentWatts, "the last 30 seconds, with nothing more to wait for")
        rideHub.endRide()
    }

    @Test
    fun `a bike Signal Lost reaches the TV Companion as a banner and a lost bike, with the HR Strap still reading`() = runBlocking {
        script = simulatedRide {
            segment(2.seconds, watts = 150, cadenceRpm = 85.0, resistance = 30, heartRateBpm = 120)
            segment(30.seconds, watts = null, cadenceRpm = 0.0, resistance = 0, heartRateBpm = 121)
        }
        val tv = tvCompanion()
        val link = tvLink(TvFinder { flowOf(tv) })
        scope.launch { link.follow(rideHub.state) }

        rideHub.startRide(RidePlan.FreeRide, scope)

        await(timeout = WAIT) { messages -> messages.any { it is HubMessage.OverlayFrame && it.bikeLost } }
        val lost = received.value.filterIsInstance<HubMessage.OverlayFrame>().first { it.bikeLost }
        assertEquals(null, lost.watts)
        assertEquals(null, lost.knob)
        assertEquals(false, lost.heartRateLost)
        assertTrue(lost.heartRateBpm != null)
        assertTrue(lost.banner!!.startsWith("Bike Signal Lost"), "the Ride Screen's own words: ${lost.banner}")
        rideHub.endRide()
    }

    @Test
    fun `an HR Strap Signal Lost reaches the TV Companion as a banner and a lost strap, with the bike still reading`() = runBlocking {
        script = simulatedRide {
            segment(2.seconds, watts = 150, cadenceRpm = 85.0, resistance = 30, heartRateBpm = 120)
            segment(30.seconds, watts = 150, cadenceRpm = 85.0, resistance = 30)
        }
        val tv = tvCompanion()
        val link = tvLink(TvFinder { flowOf(tv) })
        scope.launch { link.follow(rideHub.state) }

        rideHub.startRide(RidePlan.FreeRide, scope)

        await(timeout = WAIT) { messages -> messages.any { it is HubMessage.OverlayFrame && it.heartRateLost } }
        val lost = received.value.filterIsInstance<HubMessage.OverlayFrame>().first { it.heartRateLost }
        assertEquals(null, lost.heartRateBpm)
        assertEquals(false, lost.bikeLost)
        assertEquals(150, lost.watts)
        assertTrue(lost.banner!!.startsWith("HR"), "the Ride Screen's own words: ${lost.banner}")
        rideHub.endRide()
    }

    @Test
    fun `pausing the ride marks the frames paused and resuming clears it`() = runBlocking {
        val tv = tvCompanion()
        val link = tvLink(TvFinder { flowOf(tv) })
        scope.launch { link.follow(rideHub.state) }
        rideHub.startRide(RidePlan.FreeRide, scope)
        awaitTvStatus(link)

        rideHub.pause()
        await { messages -> messages.lastOrNull().let { it is HubMessage.OverlayFrame && it.paused } }
        rideHub.resume()

        await { messages -> messages.lastOrNull().let { it is HubMessage.OverlayFrame && !it.paused } }
        rideHub.endRide()
    }

    @Test
    fun `a queued video the TV plays keeps its furthest position, matched by trimmed title and channel`() = runBlocking {
        val tv = tvCompanion()
        val link = tvLink(TvFinder { flowOf(tv) })
        scope.launch { link.follow(rideHub.state) }
        scope.launch { link.nowPlaying.collect(rideHub::recordNowPlaying) }
        rideHub.startRide(RidePlan.FreeRide, scope, queue = listOf(rookEndgames, opening))
        awaitTvStatus(link)

        tvSays(TvMessage.NowPlaying("Rook endgames ", "Chess Club ", positionSeconds = 600, durationSeconds = 1500))
        awaitProgress("rook") { it.furthestSeconds == 600 }
        tvSays(TvMessage.NowPlaying("Rook endgames", "Chess Club", positionSeconds = 300, durationSeconds = 1500))
        tvSays(TvMessage.NowPlaying("opening", "Chess Club", positionSeconds = 30, durationSeconds = 1800))
        awaitProgress("opening") { it.furthestSeconds == 30 }

        val rook = assertNotNull(watchProgress.progress("rook"))
        assertEquals(600, rook.furthestSeconds)
        assertEquals(1500, rook.durationSeconds)
        assertTrue(rook.partlyWatched)
        rideHub.endRide()
    }

    @Test
    fun `two queued videos with the same title and channel are credited in turn, the first until it is watched`() = runBlocking {
        val partOne = youTube.upload(chess, "part1", Instant.parse("2026-11-23T12:00:00Z"), durationSeconds = 600, title = "Weekly blitz")
            .toVideo().toQueuedVideo()
        val partTwo = youTube.upload(chess, "part2", Instant.parse("2026-11-30T12:00:00Z"), durationSeconds = 600, title = "Weekly blitz")
            .toVideo().toQueuedVideo()
        val tv = tvCompanion()
        val link = tvLink(TvFinder { flowOf(tv) })
        scope.launch { link.follow(rideHub.state) }
        scope.launch { link.nowPlaying.collect(rideHub::recordNowPlaying) }
        rideHub.startRide(RidePlan.FreeRide, scope, queue = listOf(partOne, partTwo))
        awaitTvStatus(link)

        tvSays(TvMessage.NowPlaying("Weekly blitz", "Chess Club", positionSeconds = 590, durationSeconds = 600))
        awaitProgress("part1") { it.watched }
        tvSays(TvMessage.NowPlaying("Weekly blitz", "Chess Club", positionSeconds = 60, durationSeconds = 600))
        awaitProgress("part2") { it.furthestSeconds == 60 }

        assertEquals(590, watchProgress.progress("part1")?.furthestSeconds)
        rideHub.endRide()
    }

    @Test
    fun `a live stream, the Fallback Channel and a video not in the queue never get Watch Progress`() = runBlocking {
        val tv = tvCompanion()
        val link = tvLink(TvFinder { flowOf(tv) })
        scope.launch { link.follow(rideHub.state) }
        scope.launch { link.nowPlaying.collect(rideHub::recordNowPlaying) }
        rideHub.startRide(RidePlan.FreeRide, scope, queue = listOf(opening, liveNews, fallbackStream))
        awaitTvStatus(link)

        // A live stream reports its DVR window as its length, with the position at the live edge.
        tvSays(TvMessage.NowPlaying("Watch BBC News", "BBC News", positionSeconds = 13 * 3600, durationSeconds = 14 * 3600))
        tvSays(TvMessage.NowPlaying("lofi radio", "Lofi Girl", positionSeconds = 7200, durationSeconds = 4 * 3600))
        tvSays(TvMessage.NowPlaying("Something else", "Chess Club", positionSeconds = 60, durationSeconds = 600))
        tvSays(TvMessage.NowPlaying("opening", "Chess Club", positionSeconds = 1700, durationSeconds = 1800))
        awaitProgress("opening") { it.watched }

        assertEquals(null, watchProgress.progress("bbc"))
        assertEquals(null, watchProgress.progress("lofi"))
        rideHub.endRide()
    }

    @Test
    fun `pausing the ride pauses the video and resuming it plays the video on`() = runBlocking {
        val tv = tvCompanion()
        val link = tvLink(TvFinder { flowOf(tv) })
        scope.launch { link.follow(rideHub.state) }
        rideHub.startRide(RidePlan.FreeRide, scope, queue = listOf(opening))
        awaitTvStatus(link)

        rideHub.pause()
        await { HubMessage.PauseVideo in it }
        rideHub.resume()
        await { HubMessage.ResumeVideo in it }

        val commands = received.value.filter { it == HubMessage.PauseVideo || it == HubMessage.ResumeVideo }
        assertEquals(listOf(HubMessage.PauseVideo, HubMessage.ResumeVideo), commands)
        rideHub.endRide()
    }

    @Test
    fun `a ride resumed while the link was down plays the video on once the TV rejoins`() = runBlocking {
        val tv = tvCompanion()
        val link = tvLink(TvFinder { flowOf(tv) })
        scope.launch { link.follow(rideHub.state) }
        rideHub.startRide(RidePlan.FreeRide, scope, queue = listOf(opening))
        awaitTvStatus(link)
        rideHub.pause()
        await { HubMessage.PauseVideo in it }

        dropTv(tv)
        rideHub.resume()
        tvCompanion(port = tv.port)

        await { HubMessage.ResumeVideo in it }
        assertTrue(HubMessage.PauseVideo !in received.value, "the rejoined TV isn't paused again: ${received.value}")
        rideHub.endRide()
    }

    @Test
    fun `Skip video on the Ride Screen tells the TV Companion to skip to the next video`() = runBlocking {
        val tv = tvCompanion()
        val link = tvLink(TvFinder { flowOf(tv) })
        scope.launch { link.follow(rideHub.state) }
        rideHub.startRide(RidePlan.FreeRide, scope, queue = listOf(opening))
        awaitTvStatus(link)

        link.skipVideo()

        await { HubMessage.SkipVideo in it }
        rideHub.endRide()
    }

    private fun tvLink(finder: TvFinder, retryDelay: (Int) -> Duration = { 50.milliseconds }) = TvLink(
        finder,
        settings,
        stepName = { context.getString(stepNameRes(it)) },
        signalBanner = { signalBannerText(it, context.resources) },
        retryDelay = retryDelay,
    )

    /** Waits for the TV Companion to have the ride and say what it shows. */
    private suspend fun awaitTvStatus(link: TvLink) {
        withTimeout(WAIT) { link.playlistStatus.first { it != null } }
    }

    private suspend fun awaitOverlay(link: TvLink, expected: TvOverlay) {
        withTimeout(WAIT) { link.overlay.first { it == expected } }
    }

    /**
     * The TV Companion's end of the link, listening on localhost, answering
     * each playlist with [status] and each placement of the overlay with
     * what it shows; returns where to find it.
     */
    private suspend fun tvCompanion(
        protocolVersion: Int = LinkProtocol.VERSION,
        status: PlaylistStatus = PlaylistStatus.Opened,
        port: Int = 0,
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
                    is HubMessage.StateSync -> {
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
        return TvAddress("127.0.0.1", server.start(listenOn = port))
    }

    /** Takes the TV Companion at [address] off the network, as a TV that was switched off, and forgets what it received. */
    private fun dropTv(address: TvAddress) {
        servers.last { it.port == address.port }.stop()
        received.value = emptyList()
    }

    /** The playlist [this] tells the TV Companion to open, if any. */
    private fun HubMessage.opens(): String? = when (this) {
        is HubMessage.StateSync -> playlistId
        is HubMessage.OpenPlaylist -> playlistId
        else -> null
    }

    /** The TV Companion last started tells the Ride Hub [message]. */
    private suspend fun tvSays(message: TvMessage) = servers.last().send(message)

    private suspend fun awaitProgress(videoId: String, condition: (WatchProgress) -> Boolean) {
        withTimeout(WAIT) { watchProgress.all().first { all -> all.any { it.videoId == videoId && condition(it) } } }
    }

    /** Waits for what the TV Companion received to meet [condition]; on timeout, fails with what it did receive. */
    private suspend fun await(timeout: Duration = WAIT, condition: (List<HubMessage>) -> Boolean) {
        withTimeoutOrNull(timeout) { received.first(condition) }
            ?: throw AssertionError("Timed out after $timeout; the TV Companion received: ${received.value}")
    }
}
