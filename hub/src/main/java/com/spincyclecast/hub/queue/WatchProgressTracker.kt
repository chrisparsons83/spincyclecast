package com.spincyclecast.hub.queue

import com.spincyclecast.hub.storage.WatchProgress
import com.spincyclecast.hub.storage.WatchProgressDao
import com.spincyclecast.shared.TvMessage
import java.time.Clock

/**
 * Keeps Watch Progress from what the TV says is playing. YouTube's media
 * session carries no video ID, so a report is matched to the ride's Ride
 * Queue by trimmed title and channel, and the furthest position per video is
 * kept. When several queued videos share a title and channel (a series that
 * reuses its title), the report goes to the first of them not yet watched. A live stream reports a DVR window rather than a length, so queued
 * live items and the Fallback Channel never get Watch Progress.
 */
class WatchProgressTracker(private val progress: WatchProgressDao, private val wallClock: Clock) {

    /** Records [nowPlaying] against the video of [queue] it matches; a no-op when it matches none. */
    suspend fun record(queue: List<QueuedVideo>, nowPlaying: TvMessage.NowPlaying) {
        val title = nowPlaying.title.trim()
        val channel = nowPlaying.channel.trim()
        val matches = queue.filter { it.title.trim() == title && it.channelTitle.trim() == channel }
        val stored = matches.associate { it.videoId to progress.progress(it.videoId) }
        val video = matches.firstOrNull { stored[it.videoId]?.watched != true } ?: matches.firstOrNull() ?: return
        if (video.live || video.fallbackChannel) return
        val position = nowPlaying.positionSeconds.coerceIn(0, video.durationSeconds)
        val furthest = maxOf(position, stored[video.videoId]?.furthestSeconds ?: 0)
        progress.save(WatchProgress(video.videoId, furthest, video.durationSeconds, wallClock.instant()))
    }
}
