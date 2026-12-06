package com.spincyclecast.tv

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView
import kotlin.math.roundToInt

/**
 * Draws the Telemetry Overlay over whatever is on the TV, as a
 * `TYPE_APPLICATION_OVERLAY` window that never takes focus or touches: for
 * now a full-height strip on the right showing live watts. Drawing needs the
 * overlay permission, granted once over adb.
 */
class OverlayWindow(private val context: Context) {
    private val windows = context.getSystemService(WindowManager::class.java)
    private var strip: TextView? = null

    fun show(overlay: TelemetryOverlay) {
        when (overlay) {
            TelemetryOverlay.Hidden -> remove()
            is TelemetryOverlay.Showing -> {
                val view = strip ?: add() ?: return
                view.text = context.getString(R.string.overlay_watts, overlay.watts?.toString() ?: NO_VALUE)
            }
        }
    }

    private fun add(): TextView? {
        if (!Settings.canDrawOverlays(context)) {
            Log.w(TAG, "No overlay permission; grant it with adb (see docs/tv-companion-setup.md)")
            return null
        }
        val view = TextView(context).apply {
            setBackgroundColor(Color.argb(170, 0, 0, 0))
            setTextColor(Color.WHITE)
            textSize = 40f
            gravity = Gravity.CENTER
        }
        val params = WindowManager.LayoutParams(
            (context.resources.displayMetrics.widthPixels * STRIP_WIDTH).roundToInt(),
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.END or Gravity.TOP }
        windows.addView(view, params)
        strip = view
        return view
    }

    private fun remove() {
        strip?.let(windows::removeView)
        strip = null
    }

    private companion object {
        const val TAG = "TvCompanion"
        const val STRIP_WIDTH = 0.2
        const val NO_VALUE = "--"
    }
}
