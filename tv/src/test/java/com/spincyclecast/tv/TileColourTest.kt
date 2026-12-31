package com.spincyclecast.tv

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.spincyclecast.design.Palette
import com.spincyclecast.shared.Fit
import com.spincyclecast.shared.OverlaySide
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertTrue

/** What colour the Telemetry Overlay's tiles are, read from the pixels drawn over a black screen. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-rUS-w960dp-h540dp-land-xhdpi")
class TileColourTest {

    @get:Rule
    val compose = createComposeRule()

    private var frame by mutableStateOf(previewFrame)
    private var side by mutableStateOf(OverlaySide.Right)
    private lateinit var view: View

    private val glass = Palette.TvCardFill.compositeOver(Color.Black)
    private val inRange = Palette.InRangeTint.compositeOver(glass)

    @Test
    fun `the next card turns yellow at 10 seconds left and not at 11, in the last step too`() = onEachSide {
        for (next in listOf(previewFrame.nextStep, null)) {
            frame = previewFrame.copy(step = previewFrame.step?.copy(secondsLeft = 11), nextStep = next)
            assertTile(NEXT_TILE, glass)
            frame = frame.copy(step = frame.step?.copy(secondsLeft = 10))
            assertTile(NEXT_TILE, Palette.Highlight)
        }
    }

    @Test
    fun `each tile takes its own number's fit, filling solid when it is out of range`() = onEachSide {
        frame = previewFrame.copy(wattsFit = Fit.Under, cadenceFit = Fit.In, heartRateFit = Fit.Over)
        assertTile(WATTS_TILE, Palette.BandUnder)
        assertTile(CADENCE_TILE, inRange)
        assertTile(HEART_RATE_TILE, Palette.BandOver)

        frame = previewFrame.copy(wattsFit = Fit.In, cadenceFit = Fit.Over, heartRateFit = null)
        assertTile(WATTS_TILE, inRange)
        assertTile(CADENCE_TILE, Palette.BandOver)
        assertTile(HEART_RATE_TILE, glass)
    }

    @Test
    fun `the bike's Signal Lost leaves its tiles plain`() = onEachSide {
        frame = previewBikeLost
        assertTile(WATTS_TILE, glass)
        assertTile(CADENCE_TILE, glass)
    }

    private fun onEachSide(check: () -> Unit) {
        compose.setContent {
            view = LocalView.current
            Box(Modifier.fillMaxSize()) {
                TelemetryCards(TelemetryOverlay.Showing(side, previewSteps, frame), Modifier.overlayWindowSize(side))
            }
        }
        for (each in listOf(OverlaySide.Right, OverlaySide.Bottom)) {
            side = each
            check()
        }
    }

    /** The tile's left edge, half-way down and inside its border, where nothing is written or charted, is [expected]. */
    private fun assertTile(tag: String, expected: Color) {
        compose.waitForIdle()
        val bounds = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
        val drawn = compose.runOnUiThread {
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(android.graphics.Color.BLACK)
            view.draw(Canvas(bitmap))
            Color(bitmap.getPixel((bounds.left + 5).roundToInt(), bounds.center.y.roundToInt()))
        }
        val near = listOf(drawn.red - expected.red, drawn.green - expected.green, drawn.blue - expected.blue).all { abs(it) < 0.02f }
        assertTrue(near, "$tag on the $side is #%08X, not #%08X".format(drawn.toArgb(), expected.toArgb()))
    }
}
