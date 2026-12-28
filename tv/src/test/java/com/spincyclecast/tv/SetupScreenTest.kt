package com.spincyclecast.tv

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.spincyclecast.shared.LinkProtocol
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.Test

/** What opening the TV Companion shows. */
@RunWith(RobolectricTestRunner::class)
class SetupScreenTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `the title says which version this is, beside the protocol version`() {
        compose.setContent {
            SetupScreen(overlayAllowed = true, listenerAllowed = true, version = "0.1.151-a1b2c3d")
        }

        compose.onNodeWithText("TV Companion 0.1.151-a1b2c3d · protocol v${LinkProtocol.VERSION}").assertIsDisplayed()
    }
}
