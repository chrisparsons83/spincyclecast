package dev.spincyclecast.onnprobe

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Throwaway probe for the ticket "Test the YouTube-app-plus-overlay route on the
 * existing Onn device". Draws a right-hand telemetry strip that ticks at 1 Hz, and
 * opens YouTube URLs in YouTube's TV app from the background, as the TV Companion would.
 *
 * Actions (am start-foreground-service -a <action>): show, hide, toggle, open (-d url), stop.
 */
class OverlayService : Service() {
    private val tag = "OnnProbe"
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var wm: WindowManager
    private var strip: TextView? = null
    private val startedAt = SystemClock.elapsedRealtime()
    private var ticks = 0L
    private var lateTicks = 0L
    private var nextTickAt = 0L

    private val tick = object : Runnable {
        override fun run() {
            val now = SystemClock.uptimeMillis()
            if (nextTickAt != 0L && now - nextTickAt > 100) lateTicks++
            ticks++
            render()
            nextTickAt = (if (nextTickAt == 0L) now else nextTickAt) + 1000
            handler.postAtTime(this, nextTickAt)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel("probe", "Overlay probe", NotificationManager.IMPORTANCE_LOW)
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        goForeground()
        val action = intent?.action ?: "show"
        Log.i(tag, "action=$action data=${intent?.data} canDrawOverlays=${Settings.canDrawOverlays(this)}")
        when (action) {
            "show" -> show()
            "hide" -> hide()
            "toggle" -> if (strip?.visibility == View.VISIBLE) hide() else show()
            "open" -> intent?.data?.let { openInYouTube(it.toString()) }
            "stop" -> { removeStrip(); stopSelf() }
            else -> Log.w(tag, "unknown action $action")
        }
        return START_NOT_STICKY
    }

    private fun goForeground() {
        val n = Notification.Builder(this, "probe")
            .setContentTitle("Onn Overlay Probe")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, n)
        }
    }

    private fun show() {
        if (!Settings.canDrawOverlays(this)) {
            Log.e(tag, "overlay permission NOT granted; run appops set ... SYSTEM_ALERT_WINDOW allow")
            return
        }
        val view = strip ?: createStrip().also { strip = it }
        view.visibility = View.VISIBLE
        if (ticks == 0L) handler.post(tick)
        Log.i(tag, "strip shown")
    }

    private fun hide() {
        strip?.visibility = View.GONE
        Log.i(tag, "strip hidden")
    }

    private fun removeStrip() {
        handler.removeCallbacks(tick)
        strip?.let { wm.removeView(it) }
        strip = null
        Log.i(tag, "strip removed; ticks=$ticks lateTicks=$lateTicks")
    }

    private fun createStrip(): TextView {
        val view = TextView(this).apply {
            setBackgroundColor(Color.argb(170, 0, 0, 0))
            setTextColor(Color.WHITE)
            textSize = 28f
            setPadding(32, 48, 32, 48)
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val width = (resources.displayMetrics.widthPixels * 0.18).roundToInt()
        val params = WindowManager.LayoutParams(
            width,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.END or Gravity.TOP }
        wm.addView(view, params)
        return view
    }

    private fun render() {
        val s = (SystemClock.elapsedRealtime() - startedAt) / 1000
        val watts = (125 + 40 * sin(s / 20.0)).roundToInt()
        val rpm = (80 + 8 * sin(s / 13.0)).roundToInt()
        val hr = (124 + 6 * sin(s / 31.0)).roundToInt()
        strip?.text = "%02d:%02d\n\n%d W\n%d rpm\n%d bpm\nR 32\n\nlate %d/%d"
            .format(s / 60, s % 60, watts, rpm, hr, lateTicks, ticks)
    }

    private fun openInYouTube(url: String) {
        val intent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))
            .setPackage("com.google.android.youtube.tv")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            startActivity(intent)
            Log.i(tag, "opened $url in YouTube TV app")
        } catch (e: Exception) {
            Log.e(tag, "failed to open $url", e)
        }
    }

    override fun onDestroy() {
        removeStrip()
        super.onDestroy()
    }
}
