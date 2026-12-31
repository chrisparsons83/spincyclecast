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
import com.spincyclecast.shared.CurrentStep
import com.spincyclecast.shared.Fit
import com.spincyclecast.shared.HubMessage
import com.spincyclecast.shared.NextStep
import com.spincyclecast.shared.OverlaySide
import com.spincyclecast.shared.RpmRange
import com.spincyclecast.shared.WattRange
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
        Strip(frame)
    }

    @Test
    fun `Telemetry Overlay as a bottom band`() = capture("overlay-band") {
        TelemetryCards(
            TelemetryOverlay.Showing(OverlaySide.Bottom, previewSteps, frame),
            Modifier.align(Alignment.BottomCenter).overlayWindowSize(OverlaySide.Bottom),
        )
    }

    @Test
    fun `Signal Lost banner`() = capture("signal-lost") {
        Strip(frame.copy(watts = null, wattsFit = null, knob = null, cadenceRpm = null, cadenceRange = null, cadenceFit = null, bikeLost = true))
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

    private val frame = HubMessage.OverlayFrame(
        watts = 168, wattsFit = Fit.In, averageWatts = 131,
        step = CurrentStep("Interval 2/2", index = 4, WattRange(160, 175), secondsLeft = 45),
        nextStep = NextStep("Cool-down", WattRange(80, 95), lengthSeconds = 120),
        knob = 36, cadenceRpm = 92, cadenceRange = RpmRange(88, 95), cadenceFit = Fit.In,
        heartRateBpm = 151, kcal = 212, elapsedSeconds = 615, remainingSeconds = 165,
    )
}
