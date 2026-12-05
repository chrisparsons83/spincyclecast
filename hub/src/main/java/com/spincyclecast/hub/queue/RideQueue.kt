package com.spincyclecast.hub.queue

/** One video in a Ride Queue, as it is stored with the ride. */
data class QueuedVideo(
    val videoId: String,
    val title: String,
    val channelTitle: String,
    /** The video's full length; zero for a live stream. */
    val durationSeconds: Int,
    val live: Boolean,
    /** True for the Fallback Channel's live stream at the end of the queue. */
    val fallbackChannel: Boolean,
)

fun FeedVideo.toQueuedVideo() = QueuedVideo(
    videoId = videoId,
    title = title,
    channelTitle = channelTitle,
    durationSeconds = durationSeconds,
    live = live,
    fallbackChannel = false,
)

/**
 * The coverage meter: queued time against the ride's length, one segment per
 * queued video counting its full length. A Free Ride has no length, so its
 * queue is never short.
 */
data class CoverageMeter(val queue: List<QueuedVideo>, val rideLengthSeconds: Int?) {
    val segmentSeconds: List<Int> get() = queue.map { it.durationSeconds }

    val queuedSeconds: Int get() = segmentSeconds.sum()

    /** How much longer the ride is than the queue; zero when the queue covers it. */
    val shortBySeconds: Int get() = rideLengthSeconds?.let { (it - queuedSeconds).coerceAtLeast(0) } ?: 0
}
