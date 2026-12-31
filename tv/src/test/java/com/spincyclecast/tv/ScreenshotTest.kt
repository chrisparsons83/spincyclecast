package com.spincyclecast.tv

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.spincyclecast.shared.HubMessage
import com.spincyclecast.shared.OverlaySide
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test

/**
 * The README's TV screenshots: the Telemetry Overlay and the Signal Lost
 * banner where [OverlayWindow] puts them, over [VideoStandIn]. A plain test
 * run only draws them; `./check recordRoborazziDebug` writes the images to
 * `docs/screenshots/tv`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// A 1080p Google TV: 960 × 540 dp.
@Config(qualifiers = "en-rUS-w960dp-h540dp-land-xhdpi")
class ScreenshotTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `Telemetry Overlay as a right-side strip during a Workout`() = capture("overlay-strip") {
        Strip(previewFrame)
    }

    @Test
    fun `Telemetry Overlay as a bottom band, with the watts over`() = capture("overlay-band") {
        TelemetryCards(
            TelemetryOverlay.Showing(OverlaySide.Bottom, previewSteps, previewOver),
            Modifier.align(Alignment.BottomCenter).overlayWindowSize(OverlaySide.Bottom),
        )
    }

    @Test
    fun `Signal Lost banner`() = capture("signal-lost") {
        Strip(previewBikeLost)
        // Beside a right strip the banner's window takes the rest of the width.
        SignalBanner(
            OverlayBanner("Bike Signal Lost · pausing in 7 s", lost = true),
            OverlaySide.Right,
            Modifier.align(Alignment.TopStart).width(960.dp - stripWidth()),
        )
    }

    @Composable
    private fun BoxScope.Strip(frame: HubMessage.OverlayFrame) {
        TelemetryCards(
            TelemetryOverlay.Showing(OverlaySide.Right, previewSteps, frame),
            Modifier.align(Alignment.CenterEnd).overlayWindowSize(OverlaySide.Right),
        )
    }

    private fun capture(name: String, windows: @Composable BoxScope.() -> Unit) {
        compose.setContent {
            Box(Modifier.fillMaxSize()) {
                VideoStandIn()
                windows()
            }
        }
        compose.onRoot().captureRoboImage("$name.png")
    }
}
