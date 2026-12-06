package com.spincyclecast.tv

import android.content.Context
import android.graphics.PixelFormat
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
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
 * wide, or top or bottom as a full-width band. Drawing needs the overlay
 * permission, granted once over adb.
 */
class OverlayWindow(private val context: Context) {
    private val windows = context.getSystemService(WindowManager::class.java)
    private var window: Window? = null

    fun show(overlay: TelemetryOverlay) {
        when (overlay) {
            TelemetryOverlay.Hidden -> remove()
            is TelemetryOverlay.Showing -> {
                val shown = window ?: add(overlay.side) ?: return
                if (shown.side != overlay.side) {
                    windows.updateViewLayout(shown.view, layoutFor(overlay.side))
                    shown.side = overlay.side
                }
                shown.overlay = overlay
            }
        }
    }

    private fun add(side: OverlaySide): Window? {
        if (!Settings.canDrawOverlays(context)) {
            Log.w(LOG_TAG, "No overlay permission; grant it with adb (see docs/tv-companion-setup.md)")
            return null
        }
        val added = Window(ComposeView(context), side)
        windows.addView(added.view, layoutFor(side))
        window = added
        return added
    }

    private fun remove() {
        window?.let {
            windows.removeView(it.view)
            it.destroy()
        }
        window = null
    }

    private fun layoutFor(side: OverlaySide): WindowManager.LayoutParams {
        val screen = context.resources.displayMetrics
        val strip = side == OverlaySide.Left || side == OverlaySide.Right
        return WindowManager.LayoutParams(
            if (strip) (screen.widthPixels * STRIP_WIDTH).roundToInt() else WindowManager.LayoutParams.MATCH_PARENT,
            if (strip) WindowManager.LayoutParams.MATCH_PARENT else (screen.heightPixels * BAND_HEIGHT).roundToInt(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = when (side) {
                OverlaySide.Left -> Gravity.START or Gravity.TOP
                OverlaySide.Right -> Gravity.END or Gravity.TOP
                OverlaySide.Top -> Gravity.TOP
                OverlaySide.Bottom -> Gravity.BOTTOM
            }
        }
    }

    /**
     * The overlay window's Compose view. A window added from a service has no
     * activity to own it, so it carries its own lifecycle and saved state.
     */
    private class Window(val view: ComposeView, var side: OverlaySide) : SavedStateRegistryOwner {
        private val lifecycleRegistry = LifecycleRegistry(this)
        private val savedState = SavedStateRegistryController.create(this)
        override val lifecycle: Lifecycle get() = lifecycleRegistry
        override val savedStateRegistry: SavedStateRegistry get() = savedState.savedStateRegistry

        var overlay: TelemetryOverlay.Showing? by mutableStateOf(null)

        init {
            savedState.performAttach()
            savedState.performRestore(null)
            lifecycleRegistry.currentState = Lifecycle.State.RESUMED
            view.setViewTreeLifecycleOwner(this as LifecycleOwner)
            view.setViewTreeSavedStateRegistryOwner(this)
            view.setContent { overlay?.let { TelemetryCards(it) } }
        }

        fun destroy() {
            lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        }
    }

    private companion object {
        const val STRIP_WIDTH = 0.2
        const val BAND_HEIGHT = 0.24
    }
}
