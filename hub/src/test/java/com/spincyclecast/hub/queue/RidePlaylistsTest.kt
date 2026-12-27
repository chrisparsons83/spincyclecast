package com.spincyclecast.hub.queue

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.spincyclecast.hub.RideHub
import com.spincyclecast.hub.RideHubState
import com.spincyclecast.hub.ride.RidePlan
import com.spincyclecast.hub.storage.RideHubDatabase
import com.spincyclecast.hub.storage.queuedVideos
import com.spincyclecast.hub.telemetry.SimulatedTelemetrySource
import com.spincyclecast.hub.telemetry.TestClock
import com.spincyclecast.hub.telemetry.TestWallClock
import com.spincyclecast.hub.telemetry.simulatedRide
import com.spincyclecast.hub.youtube.FakeYouTubeGateway
import com.spincyclecast.hub.youtube.Privacy
import com.spincyclecast.hub.youtube.RegionRestriction
import com.spincyclecast.hub.youtube.VideoDetails
import com.spincyclecast.hub.youtube.WrittenPlaylist
import com.spincyclecast.hub.youtube.YouTubeRefused
import com.spincyclecast.hub.youtube.YouTubeSignInNeeded
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * Each ride's Ride Queue becomes a fresh private YouTube playlist as the ride
 * starts, against the fake YouTube gateway.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class RidePlaylistsTest {

    private val dispatcher = StandardTestDispatcher()
    private val database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), RideHubDatabase::class.java)
        .setQueryCoroutineContext(dispatcher)
        .build()

    @AfterTest
    fun closeDatabase() = database.close()

    private val youTube = FakeYouTubeGateway(timeSource = dispatcher.scheduler.timeSource)
    private val chess = youTube.addChannel("chess", "Chess Club")
    private val published = Instant.parse("2026-11-20T12:00:00Z")
    private val opening = youTube.upload(chess, "opening", published, title = "Opening traps")
    private val endgame = youTube.upload(chess, "endgame", published, title = "Endgame drills")
    private val middlegame = youTube.upload(chess, "middlegame", published, title = "Middlegame plans")

    @Test
    fun `a ride's queue becomes a private playlist titled by its start, in order, and the next ride's replaces it`() = runTest(dispatcher) {
        val rideHub = rideHub()

        val first = ride(rideHub, listOf(endgame, opening))

        assertEquals(RidePlaylist.Ready(playlistId = "PLride1"), first)
        assertEquals(
            listOf(WrittenPlaylist("PLride1", "Ride · Dec 3, 10:40 am", listOf("endgame", "opening"))),
            youTube.privatePlaylists,
        )

        val second = ride(rideHub, listOf(middlegame))

        val secondId = (second as RidePlaylist.Ready).playlistId
        assertEquals(listOf(secondId), youTube.privatePlaylists.map { it.id })
        assertEquals(listOf("middlegame"), youTube.privatePlaylists.single().videoIds)
    }

    @Test
    fun `videos gone since they were queued are dropped with a notice, from the playlist and the stored queue`() = runTest(dispatcher) {
        val removed = youTube.upload(chess, "removed", published, title = "Removed")
        val madePrivate = youTube.upload(chess, "private", published, title = "Made private")
        val blocked = youTube.upload(chess, "blocked", published, title = "Blocked here")
        val rideHub = rideHub()
        val queue = listOf(opening, removed, madePrivate, blocked, endgame)
        youTube.delete("removed")
        youTube.change(madePrivate.copy(privacy = Privacy.Private))
        youTube.change(blocked.copy(regionRestriction = RegionRestriction(blocked = setOf("US"))))

        val playlist = ride(rideHub, queue)

        val dropped = listOf(removed, madePrivate, blocked).map { it.queued() }
        assertEquals(RidePlaylist.Ready("PLride1", dropped = dropped), playlist)
        assertEquals(listOf("opening", "endgame"), youTube.privatePlaylists.single().videoIds)
        assertEquals(listOf(opening, endgame).map { it.queued() }, database.rides().queuedVideos(lastRideId))
    }

    @Test
    fun `a queue with nothing left to play writes no playlist`() = runTest(dispatcher) {
        val rideHub = rideHub()
        youTube.delete("opening")

        val playlist = ride(rideHub, listOf(opening))

        assertEquals(RidePlaylist.NoQueue(dropped = listOf(opening.queued())), playlist)
        assertEquals(emptyList(), youTube.privatePlaylists)
    }

    @Test
    fun `a ride with no queue writes no playlist and leaves the last one alone`() = runTest(dispatcher) {
        val rideHub = rideHub()
        ride(rideHub, listOf(opening))

        val playlist = ride(rideHub, emptyList())

        assertEquals(RidePlaylist.NoQueue(), playlist)
        assertEquals(listOf("PLride1"), youTube.privatePlaylists.map { it.id })
    }

    @Test
    fun `when YouTube can't be written to, the playlist fails, the ride records anyway and the next ride cleans up`() = runTest(dispatcher) {
        val rideHub = rideHub()
        youTube.writesFailing = true

        val failed = ride(rideHub, listOf(opening))

        assertEquals(RidePlaylist.Failed(PlaylistFailure.Unreachable), failed)
        youTube.writesFailing = false
        ride(rideHub, listOf(endgame))
        assertEquals(listOf(listOf("endgame")), youTube.privatePlaylists.map { it.videoIds })
    }

    @Test
    fun `when YouTube can't be reached the playlist fails and the ride records anyway`() = runTest(dispatcher) {
        val rideHub = rideHub()
        youTube.offline = true

        assertEquals(RidePlaylist.Failed(PlaylistFailure.Unreachable), ride(rideHub, listOf(opening)))
    }

    @Test
    fun `adds refused for a few seconds after the playlist is created are retried until every video is in, in order`() =
        runTest(dispatcher) {
            youTube.newPlaylistsRefuseAddsFor = 3.seconds

            val playlist = ride(rideHub(), listOf(endgame, opening))

            assertEquals(RidePlaylist.Ready("PLride1"), playlist)
            assertEquals(listOf(listOf("endgame", "opening")), youTube.privatePlaylists.map { it.videoIds })
        }

    @Test
    fun `an add that went in but was reported as failed puts the video in the playlist once`() = runTest(dispatcher) {
        val rideHub = rideHub()
        youTube.connectionDropsOnAdd = true
        val playlist = start(rideHub, listOf(endgame, opening))
        advanceTimeBy(5.seconds)
        youTube.offline = false
        advanceTimeBy(1.minutes)

        assertEquals(RidePlaylist.Ready("PLride1"), playlist.value)
        assertEquals(listOf(listOf("endgame", "opening")), youTube.privatePlaylists.map { it.videoIds })
        finish(rideHub)
    }

    @Test
    fun `temporary failures that never stop end the write after about 30 seconds, however many videos are queued`() =
        runTest(dispatcher) {
            val queue = (1..40).map { youTube.upload(chess, "v$it", published) }
            youTube.newPlaylistsRefuseAddsFor = 1.hours
            val rideHub = rideHub()

            val playlist = start(rideHub, queue)
            advanceTimeBy(29.seconds)
            assertEquals(RidePlaylist.Writing(), playlist.value)

            advanceTimeBy(2.seconds)
            assertEquals(RidePlaylist.Failed(PlaylistFailure.Refused(409)), playlist.value)
            assertEquals(queue.map { it.queued() }, database.rides().queuedVideos(lastRideId))
            finish(rideHub)
        }

    @Test
    fun `a sign-in or quota error ends the write at once, saying which`() = runTest(dispatcher) {
        val rideHub = rideHub()

        youTube.addsFailWith = YouTubeRefused("POST playlistItems", 403, "quotaExceeded")
        val quota = start(rideHub, listOf(opening))
        runCurrent()
        assertEquals(RidePlaylist.Failed(PlaylistFailure.QuotaUsedUp), quota.value)
        finish(rideHub)

        youTube.addsFailWith = YouTubeSignInNeeded()
        val signIn = start(rideHub, listOf(opening))
        runCurrent()
        assertEquals(RidePlaylist.Failed(PlaylistFailure.SignInNeeded), signIn.value)
        finish(rideHub)
    }

    @Test
    fun `a video YouTube refuses is skipped and named, and gone from the stored queue, while the others go in`() =
        runTest(dispatcher) {
            youTube.refusedVideos["endgame"] = YouTubeRefused("POST playlistItems", 404, "videoNotFound")
            val rideHub = rideHub()

            val playlist = start(rideHub, listOf(opening, endgame, middlegame))
            runCurrent()

            assertEquals(RidePlaylist.Ready("PLride1", notAdded = listOf(endgame.queued())), playlist.value)
            assertEquals(listOf("opening", "middlegame"), youTube.privatePlaylists.single().videoIds)
            assertEquals(listOf(opening, middlegame).map { it.queued() }, database.rides().queuedVideos(lastRideId))
            finish(rideHub)
        }

    @Test
    fun `when time runs out with some videos in, the playlist is ready with those and the rest are named`() =
        runTest(dispatcher) {
            youTube.refusedVideos["endgame"] = YouTubeRefused("POST playlistItems", 503, "backendError")

            val playlist = ride(rideHub(), listOf(opening, endgame, middlegame))

            val missing = listOf(endgame, middlegame).map { it.queued() }
            assertEquals(RidePlaylist.Ready("PLride1", notAdded = missing), playlist)
            assertEquals(listOf("opening"), youTube.privatePlaylists.single().videoIds)
            assertEquals(listOf(opening.queued()), database.rides().queuedVideos(lastRideId))
        }

    @Test
    fun `a quota error with some videos in leaves the playlist ready with those`() = runTest(dispatcher) {
        youTube.refusedVideos["endgame"] = YouTubeRefused("POST playlistItems", 403, "quotaExceeded")

        val playlist = ride(rideHub(), listOf(opening, endgame, middlegame))

        assertEquals(RidePlaylist.Ready("PLride1", notAdded = listOf(endgame, middlegame).map { it.queued() }), playlist)
    }

    @Test
    fun `with every video refused the write fails with YouTube's status and the stored queue keeps them`() =
        runTest(dispatcher) {
            youTube.refusedVideos["opening"] = YouTubeRefused("POST playlistItems", 403, "forbidden")

            val playlist = ride(rideHub(), listOf(opening))

            assertEquals(RidePlaylist.Failed(PlaylistFailure.Refused(403)), playlist)
            assertEquals(listOf(opening.queued()), database.rides().queuedVideos(lastRideId))
        }

    @Test
    fun `Try again fills the playlist already created, and a second press while writing does nothing`() =
        runTest(dispatcher) {
            val rideHub = rideHub()
            youTube.addsFailWith = YouTubeSignInNeeded()
            val playlist = start(rideHub, listOf(opening, endgame))
            runCurrent()
            youTube.addsFailWith = null
            youTube.newPlaylistsRefuseAddsFor = 3.seconds

            rideHub.retryPlaylist()
            rideHub.retryPlaylist()
            runCurrent()
            assertEquals(RidePlaylist.Writing(), playlist.value)
            advanceTimeBy(1.minutes)

            assertEquals(RidePlaylist.Ready("PLride1"), playlist.value)
            assertEquals(listOf(listOf("opening", "endgame")), youTube.privatePlaylists.map { it.videoIds })
            assertEquals(2, youTube.videoDetailsCalls, "the first write and one more")
            finish(rideHub)
        }

    @Test
    fun `Try again doesn't add a video that had gone in after all`() = runTest(dispatcher) {
        val rideHub = rideHub()
        youTube.connectionDropsOnAdd = true
        val playlist = start(rideHub, listOf(opening, endgame))
        advanceTimeBy(1.minutes)
        assertEquals(RidePlaylist.Failed(PlaylistFailure.Unreachable), playlist.value)

        youTube.offline = false
        rideHub.retryPlaylist()
        advanceTimeBy(1.minutes)

        assertEquals(listOf(listOf("opening", "endgame")), youTube.privatePlaylists.map { it.videoIds })
        finish(rideHub)
    }

    @Test
    fun `a create that went through but was reported as failed leaves one playlist in the account`() =
        runTest(dispatcher) {
            val rideHub = rideHub()
            youTube.connectionDropsOnCreate = true
            val playlist = start(rideHub, listOf(opening))
            advanceTimeBy(5.seconds)
            youTube.offline = false
            advanceTimeBy(1.minutes)

            assertEquals(RidePlaylist.Ready("PLride1"), playlist.value)
            assertEquals(listOf("PLride1"), youTube.privatePlaylists.map { it.id })
            finish(rideHub)
        }

    @Test
    fun `a create retried within a minute of a failed ride leaves that ride's playlist alone`() = runTest(dispatcher) {
        val rideHub = rideHub()
        youTube.addsFailWith = YouTubeSignInNeeded()
        start(rideHub, listOf(opening))
        runCurrent()
        finish(rideHub)
        youTube.addsFailWith = null
        youTube.writesFailing = true

        val playlist = start(rideHub, listOf(endgame))
        runCurrent()
        youTube.writesFailing = false
        advanceTimeBy(1.minutes)

        val ready = playlist.value as RidePlaylist.Ready
        assertEquals(listOf(ready.playlistId to listOf("endgame")), youTube.privatePlaylists.map { it.id to it.videoIds })
        finish(rideHub)
    }

    @Test
    fun `Try again takes up the playlist a lost create left behind`() = runTest(dispatcher) {
        val rideHub = rideHub()
        youTube.connectionDropsOnCreate = true
        val playlist = start(rideHub, listOf(opening))
        advanceTimeBy(1.minutes)
        assertEquals(RidePlaylist.Failed(PlaylistFailure.Unreachable), playlist.value)

        youTube.offline = false
        rideHub.retryPlaylist()
        advanceTimeBy(1.minutes)

        assertEquals(RidePlaylist.Ready("PLride1"), playlist.value)
        assertEquals(listOf("PLride1"), youTube.privatePlaylists.map { it.id })
        finish(rideHub)
    }

    @Test
    fun `discarding a ride before its playlist is created leaves none behind`() = runTest(dispatcher) {
        val rideHub = rideHub()
        youTube.offline = true
        start(rideHub, listOf(opening))
        advanceTimeBy(5.seconds)

        finish(rideHub)
        rideHub.deleteRide(lastRideId)
        runCurrent()
        youTube.offline = false
        advanceTimeBy(1.minutes)

        assertEquals(emptyList(), youTube.privatePlaylists)
    }

    @Test
    fun `discarding a ride while its playlist is half written leaves none behind`() = runTest(dispatcher) {
        val rideHub = rideHub()
        youTube.refusedVideos["endgame"] = YouTubeRefused("POST playlistItems", 503, "backendError")
        start(rideHub, listOf(opening, endgame))
        advanceTimeBy(5.seconds)

        finish(rideHub)
        rideHub.deleteRide(lastRideId)
        advanceTimeBy(1.minutes)

        assertEquals(emptyList(), youTube.privatePlaylists)
    }

    @Test
    fun `discarding a ride deletes its playlist`() = runTest(dispatcher) {
        val rideHub = rideHub()
        ride(rideHub, listOf(opening))

        rideHub.deleteRide(lastRideId)
        runCurrent()

        assertEquals(emptyList(), youTube.privatePlaylists)
    }

    private var lastRideId = 0L

    private fun TestScope.rideHub(): RideHub {
        val clock = TestClock(testScheduler)
        val script = simulatedRide { segment(60.minutes, watts = 150, cadenceRpm = 85.0, resistance = 30) }
        return RideHub(
            { SimulatedTelemetrySource(script, clock) }, clock, TestWallClock(testScheduler), database.rides(), backgroundScope,
            ridePlaylists = RidePlaylists(youTube, region = "US", timeSource = testScheduler.timeSource),
        )
    }

    /** Rides a minute of a Free Ride with [queue]; returns where its playlist got to. */
    private suspend fun TestScope.ride(rideHub: RideHub, queue: List<VideoDetails>): RidePlaylist {
        val playlist = start(rideHub, queue)
        advanceTimeBy(1.minutes)
        val reached = playlist.value
        finish(rideHub)
        return reached
    }

    /** Starts a Free Ride with [queue]; returns where writing its playlist has got to. */
    private suspend fun TestScope.start(rideHub: RideHub, queue: List<VideoDetails>): StateFlow<RidePlaylist> {
        rideHub.startRide(RidePlan.FreeRide, backgroundScope, queue.map { it.queued() })
        val riding = rideHub.state.value as RideHubState.Riding
        lastRideId = riding.ride.rideId
        return riding.playlist
    }

    private fun TestScope.finish(rideHub: RideHub) {
        rideHub.endRide()
        runCurrent()
        rideHub.done()
    }

    private fun VideoDetails.queued() = toVideo().toQueuedVideo()
}
