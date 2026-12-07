package com.spincyclecast.hub.queue

import com.spincyclecast.hub.storage.WatchProgress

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

fun Video.toQueuedVideo() = QueuedVideo(
    videoId = videoId,
    title = title,
    channelTitle = channelTitle,
    durationSeconds = durationSeconds,
    live = live,
    fallbackChannel = false,
)

/**
 * The coverage meter: queued time against the ride's length, one segment per
 * queued video counting its full length, or only the time left of a partly
 * watched one, since YouTube's TV app resumes it (see [watchProgress]). A
 * live stream has no length: it fills
 * whatever is left of the ride, so a queue holding one is never short, and
 * whatever is queued after it fills nothing, as it never plays. The Fallback
 * Channel's stream is the hatched segment at the end. A Free Ride has no
 * length, so its queue is never short.
 */
data class CoverageMeter(
    val queue: List<QueuedVideo>,
    val rideLengthSeconds: Int?,
    /** Every video's Watch Progress by video ID. */
    val watchProgress: Map<String, WatchProgress> = emptyMap(),
) {
    val segments: List<MeterSegment>
        get() {
            var played = 0
            var liveReached = false
            return queue.map { video ->
                val seconds = when {
                    liveReached -> 0
                    video.live -> (rideLengthSeconds?.minus(played) ?: 0).coerceAtLeast(0)
                    else -> watchProgress[video.videoId]?.takeIf { it.partlyWatched }?.secondsLeft ?: video.durationSeconds
                }
                if (video.live) liveReached = true
                played += seconds
                MeterSegment(seconds, hatched = video.fallbackChannel)
            }
        }

    val segmentSeconds: List<Int> get() = segments.map { it.seconds }

    val queuedSeconds: Int get() = segmentSeconds.sum()

    /** How much longer the ride is than the queue; zero when the queue covers it. */
    val shortBySeconds: Int
        get() = if (queue.any { it.live }) 0 else rideLengthSeconds?.let { (it - queuedSeconds).coerceAtLeast(0) } ?: 0

    /**
     * The rider's videos queued after a live stream, which fills the rest of
     * the ride before they could play. The Fallback Channel ends the queue
     * by design, so it never counts.
     */
    val videosAfterLive: List<QueuedVideo>
        get() = queue.dropWhile { !it.live }.drop(1).filterNot { it.fallbackChannel }
}

/** One segment of the [CoverageMeter]; [hatched] for the Fallback Channel's. */
data class MeterSegment(val seconds: Int, val hatched: Boolean)
