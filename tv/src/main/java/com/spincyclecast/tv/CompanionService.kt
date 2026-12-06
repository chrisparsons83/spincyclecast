package com.spincyclecast.tv

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.util.Log
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.spincyclecast.shared.LinkProtocol
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The `specialUse` foreground service the TV Companion runs in from boot: it
 * listens for the Ride Hub, advertises the link over NSD, and draws the
 * Telemetry Overlay as the Ride Hub says.
 */
class CompanionService : LifecycleService() {
    private val companion = TvCompanion()
    private lateinit var overlay: OverlayWindow
    private var advertising: NsdManager.RegistrationListener? = null

    override fun onCreate() {
        super.onCreate()
        // The specialUse type arrived in Android 14, which the Onn runs; older devices take no type.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification())
        }
        overlay = OverlayWindow(this)
        lifecycleScope.launch {
            val port = withContext(Dispatchers.IO) { companion.start() }
            advertise(port)
        }
        lifecycleScope.launch { companion.overlay.collect(overlay::show) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        // Keep listening for the Ride Hub if the system ever stops the service.
        return START_STICKY
    }

    override fun onDestroy() {
        advertising?.let { runCatching { getSystemService(NsdManager::class.java).unregisterService(it) } }
        companion.stop()
        overlay.show(TelemetryOverlay.Hidden)
        super.onDestroy()
    }

    /** Advertises the link on [port] over NSD, so the Ride Hub can find it. */
    private fun advertise(port: Int) {
        val service = NsdServiceInfo().apply {
            serviceName = getString(R.string.app_name)
            serviceType = LinkProtocol.NSD_SERVICE_TYPE
            setPort(port)
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(service: NsdServiceInfo) {
                Log.i(TAG, "Advertising the link as ${service.serviceName} on port $port")
            }

            override fun onRegistrationFailed(service: NsdServiceInfo, errorCode: Int) {
                Log.e(TAG, "Couldn't advertise the link: error $errorCode")
            }

            override fun onServiceUnregistered(service: NsdServiceInfo) = Unit

            override fun onUnregistrationFailed(service: NsdServiceInfo, errorCode: Int) = Unit
        }
        getSystemService(NsdManager::class.java).registerService(service, NsdManager.PROTOCOL_DNS_SD, listener)
        advertising = listener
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
        private const val TAG = "TvCompanion"
        private const val CHANNEL_ID = "link"
        private const val NOTIFICATION_ID = 1

        fun start(context: Context) {
            context.startForegroundService(Intent(context, CompanionService::class.java))
        }
    }
}
