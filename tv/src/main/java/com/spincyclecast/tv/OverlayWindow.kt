package com.spincyclecast.tv

import android.content.Context
import android.graphics.PixelFormat
import android.provider.Settings
import android.util.DisplayMetrics
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.spincyclecast.shared.OverlaySide
import kotlin.math.roundToInt

/**
 * Draws the Telemetry Overlay over whatever is on the TV, as a
 * `TYPE_APPLICATION_OVERLAY` window that never takes focus or touches:
 * docked left or right as a full-height strip about a fifth of the screen
 * wide, or top or bottom as a full-width band. The Signal Lost banner is a
 * window of its own, so it shows with the overlay hidden. It runs along the
 * top of whatever of the screen the overlay leaves: beside a strip, below a
 * top band.
 * Drawing needs the overlay permission, granted once over adb.
 */
class OverlayWindow(private val context: Context) {
    private val windows = context.getSystemService(WindowManager::class.java)
    private var window: Window<TelemetryOverlay.Showing>? = null
    private var bannerWindow: Window<OverlayBanner>? = null

    /** The side [window] is docked to, which the banner keeps clear of; null with no overlay up. */
    private var dockedSide: OverlaySide? by mutableStateOf(null)

    fun show(overlay: TelemetryOverlay) {
        val before = dockedSide
        when (overlay) {
            TelemetryOverlay.Hidden -> remove()
            is TelemetryOverlay.Showing -> {
                val shown = window ?: add(overlay.side) ?: return
                if (dockedSide != overlay.side) {
                    windows.updateViewLayout(shown.view, layoutFor(overlay.side))
                    dockedSide = overlay.side
                }
                shown.content = overlay
            }
        }
        if (dockedSide != before) bannerWindow?.let { windows.updateViewLayout(it.view, bannerLayout()) }
    }

    /** Shows [banner] along the top, clear of the overlay, or takes it away when null. */
    fun showBanner(banner: OverlayBanner?) {
        if (banner == null) {
            bannerWindow?.let(::removeWindow)
            bannerWindow = null
            return
        }
        val shown = bannerWindow ?: addBannerWindow() ?: return
        shown.content = banner
    }

    private fun addBannerWindow(): Window<OverlayBanner>? {
        if (!Settings.canDrawOverlays(context)) return null
        val added = Window<OverlayBanner>(ComposeView(context)) { SignalBanner(it, dockedSide) }
        windows.addView(added.view, bannerLayout())
        bannerWindow = added
        return added
    }

    /** The banner's place, clear of the overlay at [dockedSide]. */
    private fun bannerLayout(): WindowManager.LayoutParams {
        val side = dockedSide
        val screen = context.resources.displayMetrics
        val width = if (side?.isStrip == true) screen.widthPixels - stripWidthPixels() else WindowManager.LayoutParams.MATCH_PARENT
        return overlayParams(width, WindowManager.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.TOP or when (side) {
                OverlaySide.Left -> Gravity.END
                OverlaySide.Right -> Gravity.START
                OverlaySide.Top, OverlaySide.Bottom, null -> Gravity.CENTER_HORIZONTAL
            }
            y = if (side == OverlaySide.Top) bandHeightPixels() else 0
        }
    }

    private fun add(side: OverlaySide): Window<TelemetryOverlay.Showing>? {
        if (!Settings.canDrawOverlays(context)) {
            Log.w(LOG_TAG, "No overlay permission; grant it with adb (see TV setup in docs/setup.md)")
            return null
        }
        val added = Window<TelemetryOverlay.Showing>(ComposeView(context)) { TelemetryCards(it) }
        windows.addView(added.view, layoutFor(side))
        window = added
        dockedSide = side
        return added
    }

    private fun remove() {
        window?.let(::removeWindow)
        window = null
        dockedSide = null
    }

    private fun removeWindow(window: Window<*>) {
        windows.removeView(window.view)
        window.destroy()
    }

    private fun layoutFor(side: OverlaySide): WindowManager.LayoutParams {
        val strip = side.isStrip
        return overlayParams(
            if (strip) stripWidthPixels() else WindowManager.LayoutParams.MATCH_PARENT,
            if (strip) WindowManager.LayoutParams.MATCH_PARENT else bandHeightPixels(),
        ).apply {
            gravity = when (side) {
                OverlaySide.Left -> Gravity.START or Gravity.TOP
                OverlaySide.Right -> Gravity.END or Gravity.TOP
                OverlaySide.Top -> Gravity.TOP
                OverlaySide.Bottom -> Gravity.BOTTOM
            }
        }
    }

    private fun stripWidthPixels() = stripWidthPixels(context.resources.displayMetrics)

    private fun bandHeightPixels() = bandHeightPixels(context.resources.displayMetrics)

    /** A window over other apps that never takes focus or touches. */
    private fun overlayParams(width: Int, height: Int) = WindowManager.LayoutParams(
        width,
        height,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT,
    )

    /**
     * One of the overlay's windows and its Compose view. A window added from a
     * service has no activity to own it, so it carries its own lifecycle and
     * saved state.
     */
    private class Window<T : Any>(
        val view: ComposeView,
        private val draw: @Composable (T) -> Unit,
    ) : SavedStateRegistryOwner {
        private val lifecycleRegistry = LifecycleRegistry(this)
        private val savedState = SavedStateRegistryController.create(this)
        override val lifecycle: Lifecycle get() = lifecycleRegistry
        override val savedStateRegistry: SavedStateRegistry get() = savedState.savedStateRegistry

        var content: T? by mutableStateOf(null)

        init {
            savedState.performAttach()
            savedState.performRestore(null)
            lifecycleRegistry.currentState = Lifecycle.State.RESUMED
            view.setViewTreeLifecycleOwner(this as LifecycleOwner)
            view.setViewTreeSavedStateRegistryOwner(this)
            view.setContent { content?.let { draw(it) } }
        }

        fun destroy() {
            lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        }
    }

    internal companion object {
        /** How much of the screen's width a strip takes, and of its height a band, before Overscan's margin. */
        private const val STRIP_WIDTH = 0.2
        private const val BAND_HEIGHT = 0.24

        // Each grows inward by what Overscan's margin adds over the gap, so a strip's cards keep their
        // width and a band's their height.
        fun stripWidthPixels(screen: DisplayMetrics) =
            (screen.widthPixels * STRIP_WIDTH + (OVERSCAN_SIDE - CARD_GAP).value * screen.density).roundToInt()

        fun bandHeightPixels(screen: DisplayMetrics) =
            (screen.heightPixels * BAND_HEIGHT + (OVERSCAN_TOP_BOTTOM - BAND_VIDEO_GAP).value * screen.density).roundToInt()
    }
}

/**
 * Overscan: a TV that zooms in crops the picture's outer edge, so everything
 * drawn over the video keeps this far from the screen's left and right
 * ([OVERSCAN_SIDE]) and its top and bottom ([OVERSCAN_TOP_BOTTOM]). Wider at the
 * sides, where a zoom crops more.
 */
internal val OVERSCAN_SIDE = 24.dp
internal val OVERSCAN_TOP_BOTTOM = 16.dp
