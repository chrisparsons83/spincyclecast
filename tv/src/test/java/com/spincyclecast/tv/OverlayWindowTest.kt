package com.spincyclecast.tv

import android.graphics.Rect
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import com.spincyclecast.shared.HubMessage
import com.spincyclecast.shared.OverlaySide
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowSettings
import org.robolectric.shadows.ShadowWindowManagerImpl
import kotlin.math.roundToInt
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Where [OverlayWindow] puts the Signal Lost banner so it never covers the Telemetry Overlay. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// A 1080p Google TV: 1920 × 1080 px, so a strip is 416 px wide and a band 287 px tall.
@Config(qualifiers = "en-rUS-w960dp-h540dp-land-xhdpi")
class OverlayWindowTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val context = RuntimeEnvironment.getApplication()
    private val windows = Shadow.extract<ShadowWindowManagerImpl>(context.getSystemService(WindowManager::class.java))
    private val overlayWindow = OverlayWindow(context)
    private val banner = OverlayBanner("Bike Signal Lost · pausing in 7 s", lost = true)

    @BeforeTest
    fun grantTheOverlayPermission() = ShadowSettings.setCanDrawOverlays(true)

    @Test
    fun `a left strip's cards keep clear of the screen's edges, as wide as before`() {
        assertCardsClearOfOverscan(OverlaySide.Left)

        assertEquals(List(4) { 176 * 2 }, cards().map { it.width() })
    }

    @Test
    fun `a right strip's cards keep clear of the screen's edges, as wide as before`() {
        assertCardsClearOfOverscan(OverlaySide.Right)

        assertEquals(List(4) { 176 * 2 }, cards().map { it.width() })
    }

    @Test
    fun `a top band's cards keep clear of the screen's edges, as tall as before`() {
        assertCardsClearOfOverscan(OverlaySide.Top)

        // The 259 px the band was, less 2 dp above and below.
        assertEquals(List(4) { 259 - 8 }, cards().map { it.height() })
    }

    @Test
    fun `a bottom band's cards keep clear of the screen's edges, as tall as before`() {
        assertCardsClearOfOverscan(OverlaySide.Bottom)

        assertEquals(List(4) { 259 - 8 }, cards().map { it.height() })
    }

    @Test
    fun `the banner spans the width beside a left strip`() {
        show(OverlaySide.Left)
        showBanner()

        assertBanner(besideLeftStrip)
    }

    @Test
    fun `the banner spans the width beside a right strip`() {
        show(OverlaySide.Right)
        showBanner()

        assertBanner(besideRightStrip)
    }

    @Test
    fun `the banner sits just below a top band`() {
        show(OverlaySide.Top)
        showBanner()

        assertBanner(belowTopBand)
    }

    @Test
    fun `the banner spans the top of the screen over a bottom band`() {
        show(OverlaySide.Bottom)
        showBanner()

        assertBanner(acrossTheTop)
    }

    @Test
    fun `the banner spans the top of the screen with the overlay hidden`() {
        showBanner()

        assertBanner(acrossTheTop)
    }

    @Test
    fun `a banner already up follows the overlay as it moves, hides and comes back`() {
        showBanner()

        show(OverlaySide.Right)
        assertBanner(besideRightStrip)
        show(OverlaySide.Top)
        assertBanner(belowTopBand)
        show(OverlaySide.Left)
        assertBanner(besideLeftStrip)
        show(OverlaySide.Bottom)
        assertBanner(acrossTheTop)
        show(OverlaySide.Right)
        assertBanner(besideRightStrip)
        overlayWindow.show(TelemetryOverlay.Hidden)
        idle()
        assertBanner(acrossTheTop)
        show(OverlaySide.Top)
        assertBanner(belowTopBand)
    }

    /** All four cards are whole on the screen, at least 24 dp from its sides and 16 dp from its top and bottom. */
    private fun assertCardsClearOfOverscan(side: OverlaySide) {
        show(side)

        val cards = cards()
        assertEquals(4, cards.size)
        // 24 dp and 16 dp on this 2 px/dp screen.
        val clear = Rect(48, 32, 1920 - 48, 1080 - 32)
        cards.forEach { assertTrue(clear.contains(it), "the card $it is outside $clear") }
    }

    /** Where each card is on the screen. */
    private fun cards(): List<Rect> {
        compose.waitForIdle()
        val overlay = windows.views.single { it.params.height != WindowManager.LayoutParams.WRAP_CONTENT }
        val window = bounds(overlay)
        return compose.onAllNodesWithTag(CARD).fetchSemanticsNodes().map { it.onScreen(window) }
    }

    /** Where this node is on the screen, drawn in the window at [window]. */
    private fun SemanticsNode.onScreen(window: Rect) = Rect(
        window.left + positionInRoot.x.roundToInt(),
        window.top + positionInRoot.y.roundToInt(),
        window.left + positionInRoot.x.roundToInt() + size.width,
        window.top + positionInRoot.y.roundToInt() + size.height,
    )

    private fun show(side: OverlaySide) {
        overlayWindow.show(TelemetryOverlay.Showing(side, emptyList(), HubMessage.OverlayFrame()))
        idle()
    }

    private fun showBanner() {
        overlayWindow.showBanner(banner)
        idle()
    }

    private fun idle() = shadowOf(context.mainLooper).idle()

    /**
     * The banner's window has [expected]'s edges and its bar is drawn where
     * [expected] says, neither covering the overlay, if there is one.
     */
    private fun assertBanner(expected: BannerPlace) {
        compose.waitForIdle()
        // Only the banner's window is as tall as its content.
        val (banners, overlays) = windows.views.partition { it.params.height == WindowManager.LayoutParams.WRAP_CONTENT }
        val window = bounds(banners.single())
        assertEquals(expected.window, Edges(window.left, window.top, window.right))
        val bar = compose.onNodeWithTag(SIGNAL_BANNER).fetchSemanticsNode().onScreen(window)
        assertEquals(expected.bar, Edges(bar.left, bar.top, bar.right))
        overlays.forEach { assertFalse(Rect.intersects(window, bounds(it)), "the banner $window covers the overlay ${bounds(it)}") }
        if (overlays.isNotEmpty()) cards().forEach { assertFalse(Rect.intersects(bar, it), "the banner $bar covers the card $it") }
    }

    private data class Edges(val left: Int, val top: Int, val right: Int)

    /** The banner's window, and the coloured bar drawn in it. */
    private data class BannerPlace(val window: Edges, val bar: Edges)

    // The bar is 48 px (24 dp) from the screen's sides and 32 px (16 dp) from its top, and 16 px (8 dp) from the overlay.
    private val besideLeftStrip = BannerPlace(window = Edges(416, 0, 1920), bar = Edges(416 + 16, 32, 1920 - 48))
    private val besideRightStrip = BannerPlace(window = Edges(0, 0, 1504), bar = Edges(48, 32, 1504 - 16))
    private val belowTopBand = BannerPlace(window = Edges(0, 287, 1920), bar = Edges(48, 287 + 16, 1920 - 48))
    private val acrossTheTop = BannerPlace(window = Edges(0, 0, 1920), bar = Edges(48, 32, 1920 - 48))

    private val View.params get() = layoutParams as WindowManager.LayoutParams

    /** Where the window manager puts [window] on the screen. */
    private fun bounds(window: View): Rect {
        val params = window.params
        val screen = Rect(0, 0, context.resources.displayMetrics.widthPixels, context.resources.displayMetrics.heightPixels)
        val width = if (params.width == WindowManager.LayoutParams.MATCH_PARENT) screen.width() else params.width
        val height = when (params.height) {
            WindowManager.LayoutParams.MATCH_PARENT -> screen.height()
            WindowManager.LayoutParams.WRAP_CONTENT -> window.height
            else -> params.height
        }
        val gravity = Gravity.getAbsoluteGravity(params.gravity, View.LAYOUT_DIRECTION_LTR)
        return Rect().also { Gravity.apply(gravity, width, height, screen, params.x, params.y, it) }
    }
}
