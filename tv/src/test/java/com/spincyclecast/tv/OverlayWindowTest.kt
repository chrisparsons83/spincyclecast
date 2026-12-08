package com.spincyclecast.tv

import android.graphics.Rect
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import com.spincyclecast.shared.HubMessage
import com.spincyclecast.shared.OverlaySide
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowSettings
import org.robolectric.shadows.ShadowWindowManagerImpl
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** Where [OverlayWindow] puts the Signal Lost banner so it never covers the Telemetry Overlay. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// A 1080p Google TV: 1920 × 1080 px, so a strip is 384 px wide and a band 259 px tall.
@Config(qualifiers = "en-rUS-w960dp-h540dp-land-xhdpi")
class OverlayWindowTest {

    private val context = RuntimeEnvironment.getApplication()
    private val windows = Shadow.extract<ShadowWindowManagerImpl>(context.getSystemService(WindowManager::class.java))
    private val overlayWindow = OverlayWindow(context)
    private val banner = OverlayBanner("Bike Signal Lost · pausing in 7 s", lost = true)

    @BeforeTest
    fun grantTheOverlayPermission() = ShadowSettings.setCanDrawOverlays(true)

    @Test
    fun `the banner spans the width beside a left strip`() {
        show(OverlaySide.Left)
        showBanner()

        assertBannerAt(left = 384, top = 0, right = 1920)
    }

    @Test
    fun `the banner spans the width beside a right strip`() {
        show(OverlaySide.Right)
        showBanner()

        assertBannerAt(left = 0, top = 0, right = 1536)
    }

    @Test
    fun `the banner sits just below a top band`() {
        show(OverlaySide.Top)
        showBanner()

        assertBannerAt(left = 0, top = 259, right = 1920)
    }

    @Test
    fun `the banner spans the top of the screen over a bottom band`() {
        show(OverlaySide.Bottom)
        showBanner()

        assertBannerAt(left = 0, top = 0, right = 1920)
    }

    @Test
    fun `the banner spans the top of the screen with the overlay hidden`() {
        showBanner()

        assertBannerAt(left = 0, top = 0, right = 1920)
    }

    @Test
    fun `a banner already up follows the overlay as it moves, hides and comes back`() {
        showBanner()

        show(OverlaySide.Right)
        assertBannerAt(left = 0, top = 0, right = 1536)
        show(OverlaySide.Top)
        assertBannerAt(left = 0, top = 259, right = 1920)
        show(OverlaySide.Left)
        assertBannerAt(left = 384, top = 0, right = 1920)
        show(OverlaySide.Bottom)
        assertBannerAt(left = 0, top = 0, right = 1920)
        show(OverlaySide.Right)
        assertBannerAt(left = 0, top = 0, right = 1536)
        overlayWindow.show(TelemetryOverlay.Hidden)
        idle()
        assertBannerAt(left = 0, top = 0, right = 1920)
        show(OverlaySide.Top)
        assertBannerAt(left = 0, top = 259, right = 1920)
    }

    private fun show(side: OverlaySide) {
        overlayWindow.show(TelemetryOverlay.Showing(side, emptyList(), HubMessage.OverlayFrame()))
        idle()
    }

    private fun showBanner() {
        overlayWindow.showBanner(banner)
        idle()
    }

    private fun idle() = shadowOf(context.mainLooper).idle()

    /** The banner's window has these edges, and the overlay's, if there is one, is clear of it. */
    private fun assertBannerAt(left: Int, top: Int, right: Int) {
        // Only the banner's window is as tall as its content.
        val (banners, overlays) = windows.views.partition { it.params.height == WindowManager.LayoutParams.WRAP_CONTENT }
        val placed = bounds(banners.single())
        assertEquals(Triple(left, top, right), Triple(placed.left, placed.top, placed.right))
        overlays.forEach { assertFalse(Rect.intersects(placed, bounds(it)), "the banner $placed covers the overlay ${bounds(it)}") }
    }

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
