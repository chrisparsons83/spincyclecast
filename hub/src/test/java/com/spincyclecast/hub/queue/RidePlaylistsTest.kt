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
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
import kotlin.time.Duration.Companion.minutes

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

    private val youTube = FakeYouTubeGateway()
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

        assertEquals(RidePlaylist.Failed(), failed)
        youTube.writesFailing = false
        ride(rideHub, listOf(endgame))
        assertEquals(listOf(listOf("endgame")), youTube.privatePlaylists.map { it.videoIds })
    }

    @Test
    fun `when YouTube can't be reached the playlist fails and the ride records anyway`() = runTest(dispatcher) {
        val rideHub = rideHub()
        youTube.offline = true

        assertEquals(RidePlaylist.Failed(), ride(rideHub, listOf(opening)))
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
            ridePlaylists = RidePlaylists(youTube, region = "US"),
        )
    }

    /** Rides a minute of a Free Ride with [queue]; returns where its playlist got to. */
    private suspend fun TestScope.ride(rideHub: RideHub, queue: List<VideoDetails>): RidePlaylist {
        rideHub.startRide(RidePlan.FreeRide, backgroundScope, queue.map { it.queued() })
        val riding = rideHub.state.value as RideHubState.Riding
        lastRideId = riding.ride.rideId
        advanceTimeBy(1.minutes)
        val playlist = riding.playlist.value
        rideHub.endRide()
        runCurrent()
        rideHub.done()
        return playlist
    }

    private fun VideoDetails.queued() = toVideo().toQueuedVideo()
}
