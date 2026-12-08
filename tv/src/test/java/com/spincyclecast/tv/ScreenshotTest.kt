package com.spincyclecast.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.sp
import com.github.takahirom.roborazzi.captureRoboImage
import com.spincyclecast.shared.CurrentStep
import com.spincyclecast.shared.Fit
import com.spincyclecast.shared.HubMessage
import com.spincyclecast.shared.NextStep
import com.spincyclecast.shared.OverlaySide
import com.spincyclecast.shared.OverlayStep
import com.spincyclecast.shared.WattRange
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test

/**
 * The README's TV screenshots: the Telemetry Overlay and the Signal Lost
 * banner where [OverlayWindow] puts them, over a stand-in for the video. A
 * plain test run only draws them; `./check recordRoborazziDebug` writes the
 * images to `docs/screenshots/tv`.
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
            TelemetryOverlay.Showing(OverlaySide.Bottom, steps, frame),
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(OverlayWindow.BAND_HEIGHT.toFloat()),
        )
    }

    @Test
    fun `Signal Lost banner`() = capture("signal-lost") {
        Strip(frame.copy(watts = null, wattsFit = null, knob = null, knobFit = null, cadenceRpm = null, cadenceFit = null, bikeLost = true))
        // Beside a right strip the banner's window takes the rest of the width.
        SignalBanner(
            OverlayBanner("Bike Signal Lost · pausing in 7 s", lost = true),
            Modifier.align(Alignment.TopStart).fillMaxWidth(1f - OverlayWindow.STRIP_WIDTH.toFloat()),
        )
    }

    @Composable
    private fun BoxScope.Strip(frame: HubMessage.OverlayFrame) {
        // The strip's window takes this fraction of the screen's width, at full height.
        Box(Modifier.align(Alignment.CenterEnd).fillMaxHeight().fillMaxWidth(OverlayWindow.STRIP_WIDTH.toFloat())) {
            TelemetryCards(TelemetryOverlay.Showing(OverlaySide.Right, steps, frame))
        }
    }

    private fun capture(name: String, windows: @Composable BoxScope.() -> Unit) {
        compose.setContent {
            Box(Modifier.fillMaxSize().background(Color(0xFF3A557F))) {
                Text("YouTube video", Modifier.align(Alignment.Center), color = Color(0x99FFFFFF), fontSize = 32.sp)
                windows()
            }
        }
        compose.onRoot().captureRoboImage("$name.png")
    }

    private val steps = listOf(
        OverlayStep(0, 480, WattRange(80, 95), 0xFF3B7DD8.toInt()),
        OverlayStep(480, 600, WattRange(160, 175), 0xFFD9443A.toInt()),
        OverlayStep(600, 720, WattRange(95, 110), 0xFF35B6D4.toInt()),
        OverlayStep(720, 840, WattRange(160, 175), 0xFFD9443A.toInt()),
        OverlayStep(840, 1140, WattRange(80, 95), 0xFF3B7DD8.toInt()),
    )

    private val frame = HubMessage.OverlayFrame(
        watts = 168, wattsFit = Fit.In, averageWatts = 131,
        step = CurrentStep("Interval 2/2", index = 3, WattRange(160, 175), secondsLeft = 45),
        nextStep = NextStep("Cool-down", WattRange(80, 95), lengthSeconds = 300),
        knob = 36, knobHint = 38, knobFit = Fit.Under, cadenceRpm = 92, cadenceHintRpm = 90, cadenceFit = Fit.In,
        heartRateBpm = 151, kcal = 212, elapsedSeconds = 795, remainingSeconds = 345,
    )
}
