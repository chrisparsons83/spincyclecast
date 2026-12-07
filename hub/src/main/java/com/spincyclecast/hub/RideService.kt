package com.spincyclecast.hub

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Bundle
import androidx.core.app.ServiceCompat
import androidx.core.content.IntentCompat
import androidx.core.os.bundleOf
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.spincyclecast.hub.queue.QueuedVideo
import com.spincyclecast.hub.ride.RidePlan
import com.spincyclecast.hub.storage.WorkoutFamily
import com.spincyclecast.hub.workout.WorkoutShape
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * The `connectedDevice` foreground service that owns a ride: it starts the ride
 * and records it in its own scope, so the recording survives screen lock and
 * app switches, sends it to the TV Companion, keeps Watch Progress from what
 * the TV plays, and stops once the ride has ended.
 */
class RideService : LifecycleService() {

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        ServiceCompat.startForeground(
            this, NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
        )
        val application = application as RideHubApplication
        lifecycleScope.launch {
            // The service only starts once the chosen source is open.
            val rideHub = application.environment.rideHub.filterNotNull().first()
            // The ride never waits for the TV: the link looks for it alongside.
            val sendingToTv = launch { application.tvLink.follow(rideHub.state) }
            val watching = launch { application.tvLink.nowPlaying.collect(rideHub::recordNowPlaying) }
            if (intent?.action == ACTION_RESUME) {
                rideHub.resumeRide(intent.getLongExtra(EXTRA_RIDE_ID, -1), recordingScope = lifecycleScope)
            } else {
                rideHub.startRide(intent.ridePlan(), recordingScope = lifecycleScope, queue = intent.rideQueue())
            }
            rideHub.state.first { it !is RideHubState.Riding }
            // Let the link tell the TV the ride is over before the service goes.
            sendingToTv.cancelAndJoin()
            watching.cancelAndJoin()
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
        private const val EXTRA_FAMILY = "family"
        private const val EXTRA_LENGTH_MINUTES = "lengthMinutes"
        private const val EXTRA_NUDGE_WATTS = "nudgeWatts"
        private const val EXTRA_SHAPE = "shape"
        private const val EXTRA_QUEUE = "rideQueue"
        private const val KEY_VIDEO_ID = "videoId"
        private const val KEY_TITLE = "title"
        private const val KEY_CHANNEL = "channelTitle"
        private const val KEY_DURATION = "durationSeconds"
        private const val KEY_LIVE = "live"
        private const val KEY_FALLBACK = "fallbackChannel"

        /** Starts [plan] with the Ride Queue [queue] in the service. */
        fun start(context: Context, plan: RidePlan, queue: List<QueuedVideo>) {
            val intent = Intent(context, RideService::class.java)
                .putParcelableArrayListExtra(EXTRA_QUEUE, ArrayList(queue.map { it.toBundle() }))
            if (plan is RidePlan.Workout) {
                intent.putExtra(EXTRA_FAMILY, plan.family.name)
                    .putExtra(EXTRA_LENGTH_MINUTES, plan.lengthMinutes)
                    .putExtra(EXTRA_NUDGE_WATTS, plan.nudgeWatts)
                    .putExtra(EXTRA_SHAPE, plan.shape?.name)
            }
            context.startForegroundService(intent)
        }

        /** The plan [start] put on the intent; a Free Ride when it names no Workout Family. */
        private fun Intent?.ridePlan(): RidePlan {
            val family = this?.getStringExtra(EXTRA_FAMILY)?.let(WorkoutFamily::valueOf) ?: return RidePlan.FreeRide
            return RidePlan.Workout(
                family,
                getIntExtra(EXTRA_LENGTH_MINUTES, 0),
                getIntExtra(EXTRA_NUDGE_WATTS, 0),
                getStringExtra(EXTRA_SHAPE)?.let(WorkoutShape::valueOf),
            )
        }

        /** The Ride Queue [start] put on the intent, in order; empty when none was built. */
        private fun Intent?.rideQueue(): List<QueuedVideo> {
            val videos = this?.let { IntentCompat.getParcelableArrayListExtra(it, EXTRA_QUEUE, Bundle::class.java) }
            return videos.orEmpty().map { it.toQueuedVideo() }
        }

        private fun QueuedVideo.toBundle() = bundleOf(
            KEY_VIDEO_ID to videoId,
            KEY_TITLE to title,
            KEY_CHANNEL to channelTitle,
            KEY_DURATION to durationSeconds,
            KEY_LIVE to live,
            KEY_FALLBACK to fallbackChannel,
        )

        private fun Bundle.toQueuedVideo() = QueuedVideo(
            videoId = getString(KEY_VIDEO_ID).orEmpty(),
            title = getString(KEY_TITLE).orEmpty(),
            channelTitle = getString(KEY_CHANNEL).orEmpty(),
            durationSeconds = getInt(KEY_DURATION),
            live = getBoolean(KEY_LIVE),
            fallbackChannel = getBoolean(KEY_FALLBACK),
        )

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
