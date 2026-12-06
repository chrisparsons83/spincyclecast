package com.spincyclecast.hub

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.spincyclecast.hub.queue.QueuedVideo
import com.spincyclecast.hub.queue.RidePlaylist
import com.spincyclecast.hub.ride.LiveNumbers
import com.spincyclecast.hub.ride.SignalState
import com.spincyclecast.hub.tv.TvStatus
import com.spincyclecast.shared.PlaylistStatus
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.Test

/** The Ride Screen's TV chip and what it says about the Ride Queue. */
@RunWith(RobolectricTestRunner::class)
class RideScreenTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `no TV Companion found says so`() {
        show(TvStatus.NotFound)

        compose.onNodeWithText("TV: not found").assertIsDisplayed()
    }

    @Test
    fun `a TV Companion receiving the ride shows as connected`() {
        show(TvStatus.Connected)

        compose.onNodeWithText("TV: connected").assertIsDisplayed()
    }

    @Test
    fun `a TV Companion on another protocol version asks for it to be updated`() {
        show(TvStatus.UpdateNeeded)

        compose.onNodeWithText("Update the TV Companion").assertIsDisplayed()
    }

    @Test
    fun `the TV playing the ride's playlist says so`() {
        show(TvStatus.Connected, tvPlaylistStatus = PlaylistStatus.Opened)

        compose.onNodeWithText("TV: playing the Ride Queue").assertIsDisplayed()
    }

    @Test
    fun `a TV that couldn't open the playlist says so`() {
        show(TvStatus.Connected, tvPlaylistStatus = PlaylistStatus.Failed)

        compose.onNodeWithText("TV couldn't open the Ride Queue").assertIsDisplayed()
    }

    @Test
    fun `videos dropped before the playlist was written are named`() {
        val gone = listOf(video("Opening traps"), video("Endgame drills"))

        show(TvStatus.Connected, playlist = RidePlaylist.Ready("PLride", dropped = gone))

        compose.onNodeWithText("Dropped 2 videos YouTube no longer plays: Opening traps, Endgame drills").assertIsDisplayed()
    }

    @Test
    fun `a playlist YouTube wouldn't take says so`() {
        show(TvStatus.NotFound, playlist = RidePlaylist.Failed())

        compose.onNodeWithText("Couldn't save the Ride Queue to YouTube").assertIsDisplayed()
    }

    private fun video(title: String) = QueuedVideo(title, title, "Chess Club", 600, live = false, fallbackChannel = false)

    private fun show(tvStatus: TvStatus, tvPlaylistStatus: PlaylistStatus? = null, playlist: RidePlaylist = RidePlaylist.NoQueue()) {
        compose.setContent {
            MaterialTheme {
                RideScreen(
                    numbers = LiveNumbers(),
                    secondsRidden = 0,
                    paused = false,
                    signal = SignalState(),
                    steps = emptyList(),
                    cue = null,
                    tvStatus = tvStatus,
                    tvPlaylistStatus = tvPlaylistStatus,
                    playlist = playlist,
                    onPause = {},
                    onResume = {},
                    onEndRide = {},
                )
            }
        }
    }
}
