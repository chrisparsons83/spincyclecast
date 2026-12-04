package dev.spincyclecast.mediaprobe

import android.service.notification.NotificationListenerService
import android.util.Log

/** Exists only so the system lets this app call getActiveSessions(). Starts the watcher on bind. */
class ProbeListener : NotificationListenerService() {
    override fun onListenerConnected() {
        Log.i(Probe.TAG, "notification listener connected")
        Probe.watch(applicationContext)
    }

    override fun onListenerDisconnected() {
        Log.w(Probe.TAG, "notification listener disconnected")
    }
}
