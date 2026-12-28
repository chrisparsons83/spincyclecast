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
import com.spincyclecast.hub.settings.DefaultLengths
import com.spincyclecast.hub.settings.HrBand
import com.spincyclecast.hub.settings.RememberedBike
import com.spincyclecast.hub.settings.RememberedStrap
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.Test
import kotlin.test.assertEquals

/** Settings: the remembered bike and HR Strap, each forgotten on its own, backup, and the version. */
@RunWith(RobolectricTestRunner::class)
class SettingsScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private var bike by mutableStateOf<RememberedBike?>(RememberedBike("C4:7F:51:00:12:34", "ICSE"))
    private var strap by mutableStateOf<RememberedStrap?>(RememberedStrap("E8:11:22:33:44:55", "R+2.0 2204"))
    private val forgotten = mutableListOf<String>()
    private val backupRequests = mutableListOf<String>()

    private fun showSettings() {
        compose.setContent {
            MaterialTheme {
                SettingsScreen(
                    steadyWattsChanges = emptyList(),
                    hrBand = HrBand.Default,
                    defaultLengths = DefaultLengths(),
                    onEditSteadyWatts = {},
                    onHrBandChange = {},
                    onDefaultLengthsChange = {},
                    youTubeSignedIn = true,
                    onSignInToYouTube = {},
                    onBack = {},
                    version = "0.1.151-a1b2c3d",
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
}
