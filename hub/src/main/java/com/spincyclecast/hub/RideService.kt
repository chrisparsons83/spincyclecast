package com.spincyclecast.hub

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import androidx.core.app.ServiceCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * The `connectedDevice` foreground service that owns a ride: it starts the ride
 * and records it in its own scope, so the recording survives screen lock and
 * app switches, and stops once the ride has ended.
 */
class RideService : LifecycleService() {

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        ServiceCompat.startForeground(
            this, NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
        )
        val environment = (application as RideHubApplication).environment
        lifecycleScope.launch {
            // The service only starts once the chosen source is open.
            val rideHub = environment.rideHub.filterNotNull().first()
            if (intent?.action == ACTION_RESUME) {
                rideHub.resumeRide(intent.getLongExtra(EXTRA_RIDE_ID, -1), recordingScope = lifecycleScope)
            } else {
                rideHub.startFreeRide(recordingScope = lifecycleScope)
            }
            rideHub.state.first { it !is RideHubState.Riding }
            ServiceCompat.stopForeground(this@RideService, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        // Crash recovery picks up an interrupted ride; the system never restarts one half-way.
        return START_NOT_STICKY
    }

    private fun notification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.ride_channel_name), NotificationManager.IMPORTANCE_LOW),
        )
        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_ride)
            .setContentTitle(getString(R.string.ride_notification_title))
            .setContentIntent(openApp)
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "ride"
        private const val NOTIFICATION_ID = 1
        private const val ACTION_RESUME = "resume"
        private const val EXTRA_RIDE_ID = "rideId"

        fun start(context: Context) {
            context.startForegroundService(Intent(context, RideService::class.java))
        }

        /** Picks up the interrupted ride [rideId] in the service, so it outlives the screens again. */
        fun resume(context: Context, rideId: Long) {
            context.startForegroundService(
                Intent(context, RideService::class.java)
                    .setAction(ACTION_RESUME)
                    .putExtra(EXTRA_RIDE_ID, rideId),
            )
        }
    }
}
