package com.spincyclecast.hub.storage

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.time.Instant

/**
 * How far into a YouTube video the rider has got, as seen during rides: the
 * furthest position the TV reported for it. Independent of rides, one row
 * per video.
 */
@Entity(tableName = "watch_progress")
data class WatchProgress(
    @PrimaryKey val videoId: String,
    val furthestSeconds: Int,
    /** The video's full length. */
    val durationSeconds: Int,
    /** When the TV last reported the video playing. */
    val lastSeenAt: Instant,
) {
    /** Nearly all of it has played: at least 90%. */
    val watched: Boolean get() = furthestSeconds * 10 >= durationSeconds * 9

    /** Started but not yet watched; YouTube's TV app resumes it where it got to. */
    val partlyWatched: Boolean get() = furthestSeconds > 0 && !watched

    /** What is left to play from the furthest position. */
    val secondsLeft: Int get() = (durationSeconds - furthestSeconds).coerceAtLeast(0)
}
