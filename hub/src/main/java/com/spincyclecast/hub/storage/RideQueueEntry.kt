package com.spincyclecast.hub.storage

import androidx.room.Entity
import androidx.room.ForeignKey
import com.spincyclecast.hub.queue.QueuedVideo

/** One video of the Ride Queue a ride started with, in play order. */
@Entity(
    tableName = "ride_queue_entry",
    primaryKeys = ["rideId", "position"],
    foreignKeys = [
        ForeignKey(entity = Ride::class, parentColumns = ["id"], childColumns = ["rideId"], onDelete = ForeignKey.CASCADE),
    ],
)
data class RideQueueEntry(
    val rideId: Long,
    /** The video's place in the queue, from 0. */
    val position: Int,
    val videoId: String,
    val title: String,
    val channelTitle: String,
    val durationSeconds: Int,
    val live: Boolean,
    val fallbackChannel: Boolean,
) {
    fun toQueuedVideo() = QueuedVideo(videoId, title, channelTitle, durationSeconds, live, fallbackChannel)
}

fun QueuedVideo.toRideQueueEntry(rideId: Long, position: Int) = RideQueueEntry(
    rideId = rideId,
    position = position,
    videoId = videoId,
    title = title,
    channelTitle = channelTitle,
    durationSeconds = durationSeconds,
    live = live,
    fallbackChannel = fallbackChannel,
)

/** The Ride Queue the ride [rideId] started with, in order; empty when none was built. */
suspend fun RideDao.queuedVideos(rideId: Long): List<QueuedVideo> =
    queueEntries(rideId).map { it.toQueuedVideo() }
