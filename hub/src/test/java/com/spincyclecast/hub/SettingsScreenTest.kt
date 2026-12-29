package com.spincyclecast.hub

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.spincyclecast.hub.queue.Feed
import com.spincyclecast.hub.settings.DefaultLengths
import com.spincyclecast.hub.settings.FallbackChannel
import com.spincyclecast.hub.settings.HrBand
import com.spincyclecast.hub.settings.RememberedBike
import com.spincyclecast.hub.settings.RememberedStrap
import com.spincyclecast.hub.youtube.Channel
import com.spincyclecast.hub.youtube.FakeYouTubeGateway
import com.spincyclecast.hub.youtube.PlaylistPage
import com.spincyclecast.hub.youtube.YouTubeGateway
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException
import java.time.Clock
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Settings: the remembered bike and HR Strap, each forgotten on its own, the
 * Fallback Channel, backup, and the version.
 */
@RunWith(RobolectricTestRunner::class)
class SettingsScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private var bike by mutableStateOf<RememberedBike?>(RememberedBike("C4:7F:51:00:12:34", "ICSE"))
    private var strap by mutableStateOf<RememberedStrap?>(RememberedStrap("E8:11:22:33:44:55", "R+2.0 2204"))
    private val forgotten = mutableListOf<String>()
    private val backupRequests = mutableListOf<String>()

    private var fallbackChannel by mutableStateOf<FallbackChannel?>(null)
    private val youTube = FakeYouTubeGateway().apply { addChannel("news", "BBC News") }
    private var signInTaps = 0

    /** The Ride Queue's view model, whose feed Settings lists the channels from. */
    private fun queueViewModel(gateway: YouTubeGateway = youTube) = RideQueueViewModel(gateway, Clock.systemUTC(), region = "US")

    /** Shows Settings; without a [queue], as before anything has asked YouTube for the channels. */
    private fun showSettings(queue: RideQueueViewModel? = null) {
        compose.setContent {
            val sources = queue?.sources?.collectAsStateWithLifecycle()
            val feed = sources?.value?.feed ?: Feed()
            MaterialTheme {
                SettingsScreen(
                    steadyWattsChanges = emptyList(),
                    hrBand = HrBand.Default,
                    defaultLengths = DefaultLengths(),
                    onEditSteadyWatts = {},
                    onHrBandChange = {},
                    onDefaultLengthsChange = {},
                    youTubeSignedIn = true,
                    onSignInToYouTube = {
                        signInTaps++
                        youTube.signedIn = true
                        queue?.onSignedIn()
                    },
                    onBack = {},
                    version = "0.1.151-a1b2c3d",
                    fallbackChannel = fallbackChannel,
                    subscriptions = feed.subscriptions,
                    subscriptionsStatus = feed.status,
                    onLoadSubscriptions = { queue?.loadSubscriptions() },
                    onFallbackChannelChange = { fallbackChannel = it },
                    rememberedBike = bike,
                    onForgetBike = {
                        forgotten += "bike"
                        bike = null
                    },
                    rememberedStrap = strap,
                    onForgetStrap = {
                        forgotten += "strap"
                        strap = null
                    },
                    onExportBackup = { backupRequests += "export" },
                    onRestoreBackup = { backupRequests += "restore" },
                )
            }
        }
    }

    @Test
    fun `the remembered strap is listed beside the bike and forgetting it leaves the bike`() {
        showSettings()

        compose.onNodeWithText("Bike: ICSE", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("HR Strap: R+2.0 2204", substring = true).performScrollTo().assertIsDisplayed()

        compose.onNodeWithContentDescription("Forget HR Strap").performScrollTo().performClick()

        assertEquals(listOf("strap"), forgotten)
        compose.onNodeWithText("No HR Strap remembered", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Bike: ICSE", substring = true).assertIsDisplayed()
        compose.onAllNodesWithContentDescription("Forget HR Strap").assertCountEquals(0)
        compose.onNodeWithContentDescription("Forget bike").assertIsDisplayed()
    }

    @Test
    fun `the version of this build is at the bottom`() {
        showSettings()

        compose.onNodeWithText("Version 0.1.151-a1b2c3d").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `exporting a backup goes straight to the file picker`() {
        showSettings()

        compose.onNodeWithText("Export backup").performScrollTo().performClick()

        assertEquals(listOf("export"), backupRequests)
    }

    @Test
    fun `restoring asks first, and only choosing a backup goes to the file picker`() {
        showSettings()

        compose.onNodeWithText("Restore backup").performScrollTo().performClick()
        compose.onNodeWithText("Replace all rides and settings with a backup?").assertIsDisplayed()
        assertEquals(emptyList(), backupRequests, "nothing is picked until the rider agrees")

        compose.onNodeWithText("Keep what I have").performClick()
        compose.onAllNodesWithText("Replace all rides and settings with a backup?").assertCountEquals(0)
        assertEquals(emptyList(), backupRequests)

        compose.onNodeWithText("Restore backup").performScrollTo().performClick()
        compose.onNodeWithText("Choose backup").performClick()
        assertEquals(listOf("restore"), backupRequests)
    }

    private fun chooseFallbackChannel() {
        compose.onNodeWithText("Choose").performScrollTo().performClick()
    }

    private fun assertSays(text: String) {
        compose.onNodeWithText(text, substring = true).performScrollTo().assertIsDisplayed()
    }

    private fun assertNoSignInText() {
        compose.onAllNodesWithText("Sign in to YouTube", substring = true).assertCountEquals(0)
    }

    @Test
    fun `opening Settings fetches the channels, without a visit to the wizard`() {
        showSettings(queueViewModel())

        chooseFallbackChannel()

        assertSays("BBC News")
    }

    @Test
    fun `channels not asked for yet read as loading`() {
        showSettings()

        chooseFallbackChannel()

        assertSays("Refreshing your subscriptions")
        assertNoSignInText()
    }

    @Test
    fun `channels YouTube hasn't answered with yet read as loading`() {
        val pending = object : YouTubeGateway by youTube {
            override suspend fun subscriptions(): List<Channel> = awaitCancellation()
        }
        showSettings(queueViewModel(pending))

        chooseFallbackChannel()

        assertSays("Refreshing your subscriptions")
        assertNoSignInText()
    }

    @Test
    fun `channels that couldn't be fetched say YouTube couldn't be reached, and Retry lists them`() {
        youTube.offline = true
        showSettings(queueViewModel())
        chooseFallbackChannel()
        assertSays("Couldn't reach YouTube.")
        assertNoSignInText()

        youTube.offline = false
        compose.onNodeWithText("Retry").performScrollTo().performClick()

        assertSays("BBC News")
        compose.onAllNodesWithText("Couldn't reach YouTube.").assertCountEquals(0)
    }

    @Test
    fun `a rider with no subscriptions is told so`() {
        showSettings(queueViewModel(FakeYouTubeGateway()))

        chooseFallbackChannel()

        assertSays("No subscriptions.")
        assertNoSignInText()
    }

    @Test
    fun `channels are listed while their uploads are still loading, and after those fail`() {
        var uploadsFailed = false
        val uploads = CompletableDeferred<Unit>()
        val gateway = object : YouTubeGateway by youTube {
            override suspend fun playlistItems(playlistId: String, pageToken: String?): PlaylistPage {
                uploads.await()
                uploadsFailed = true
                throw IOException("500")
            }
        }
        showSettings(queueViewModel(gateway))
        chooseFallbackChannel()
        assertSays("BBC News")

        uploads.complete(Unit)
        compose.waitForIdle()

        assertTrue(uploadsFailed)
        assertSays("BBC News")
        compose.onAllNodesWithText("Couldn't reach YouTube.").assertCountEquals(0)
    }

    @Test
    fun `a rider YouTube wants signed in can do so from the card, and the channels appear`() {
        youTube.signedIn = false
        showSettings(queueViewModel())
        chooseFallbackChannel()
        assertSays("Sign in to YouTube to choose from the channels you subscribe to.")

        compose.onNodeWithText("Sign in to YouTube").performScrollTo().performClick()

        assertEquals(1, signInTaps)
        assertSays("BBC News")
        assertNoSignInText()
    }

    @Test
    fun `a chosen channel is shown until Clear`() {
        showSettings(queueViewModel())
        chooseFallbackChannel()

        compose.onNodeWithText("BBC News").performScrollTo().performClick()

        assertEquals(FallbackChannel("news", "BBC News"), fallbackChannel)
        assertSays("BBC News")

        compose.onNodeWithText("Clear").performScrollTo().performClick()

        assertEquals(null, fallbackChannel)
        assertSays("None chosen")
    }
}
