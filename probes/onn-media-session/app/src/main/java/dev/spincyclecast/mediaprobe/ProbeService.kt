package dev.spincyclecast.mediaprobe

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log

/**
 * Stands in for the TV Companion's foreground service. Every command fetches YouTube's
 * session fresh with getActiveSessions(), as the TV Companion would.
 *
 * am start-foreground-service -n dev.spincyclecast.mediaprobe/.ProbeService -a <action>
 * Actions: watch, dump, play, pause, next, prev, stop.
 */
class ProbeService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("probe", "Media session probe", NotificationManager.IMPORTANCE_LOW)
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val n = Notification.Builder(this, "probe")
            .setContentTitle("Onn Media Session Probe")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(1, n)

        val action = intent?.action ?: "dump"
        Log.i(Probe.TAG, "service action=$action")
        when (action) {
            "watch" -> Probe.watch(applicationContext)
            "dump" -> (Probe.sessions(this) ?: emptyList()).forEach { Probe.dump(it) }
            "play" -> Probe.youtube(this)?.transportControls?.play()
            "pause" -> Probe.youtube(this)?.transportControls?.pause()
            "next" -> Probe.youtube(this)?.transportControls?.skipToNext()
            "prev" -> Probe.youtube(this)?.transportControls?.skipToPrevious()
            "stop" -> { stopSelf(); return START_NOT_STICKY }
            else -> Log.w(Probe.TAG, "unknown action $action")
        }
        if (action in setOf("play", "pause", "next", "prev")) Log.i(Probe.TAG, "sent $action to YouTube")
        return START_NOT_STICKY
    }
}
