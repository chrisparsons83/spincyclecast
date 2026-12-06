package com.spincyclecast.tv

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * The `specialUse` foreground service the TV Companion runs in from boot: it
 * listens for the Ride Hub, advertises the link over NSD, draws the
 * Telemetry Overlay as the Ride Hub says, and opens each ride's playlist in
 * YouTube's TV app.
 */
class CompanionService : LifecycleService() {
    private val companion by lazy { TvCompanion(AndroidYouTubePlayer(this), overlayPermission = { Settings.canDrawOverlays(this) }) }
    private lateinit var overlay: OverlayWindow
    private lateinit var advertiser: NsdAdvertiser

    override fun onCreate() {
        super.onCreate()
        // The specialUse type arrived in Android 14, which the Onn runs; older devices take no type.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification())
        }
        overlay = OverlayWindow(this)
        advertiser = NsdAdvertiser(this)
        lifecycleScope.launch {
            val port = try {
                withContext(Dispatchers.IO) { companion.start() }
            } catch (e: IOException) {
                Log.e(LOG_TAG, "Couldn't start listening for the Ride Hub", e)
                stopSelf()
                return@launch
            }
            advertiser.advertise(port)
        }
        lifecycleScope.launch { companion.overlay.collect(overlay::show) }
        lifecycleScope.launch { companion.banner.collect(overlay::showBanner) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        // Keep listening for the Ride Hub if the system ever stops the service.
        return START_STICKY
    }

    override fun onDestroy() {
        advertiser.stop()
        companion.stop()
        overlay.show(TelemetryOverlay.Hidden)
        overlay.showBanner(null)
        super.onDestroy()
    }

    private fun notification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.link_channel_name), NotificationManager.IMPORTANCE_LOW),
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_overlay)
            .setContentTitle(getString(R.string.link_notification_title))
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "link"
        private const val NOTIFICATION_ID = 1

        fun start(context: Context) {
            context.startForegroundService(Intent(context, CompanionService::class.java))
        }
    }
}
