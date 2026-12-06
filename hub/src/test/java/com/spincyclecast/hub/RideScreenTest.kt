package com.spincyclecast.hub

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.spincyclecast.hub.ride.LiveNumbers
import com.spincyclecast.hub.ride.SignalState
import com.spincyclecast.hub.tv.TvStatus
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.Test

/** The Ride Screen's TV chip. */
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

    private fun show(tvStatus: TvStatus) {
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
                    onPause = {},
                    onResume = {},
                    onEndRide = {},
                )
            }
        }
    }
}
