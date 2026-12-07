package com.spincyclecast.tv

/**
 * YouTube's own TV app, the TV Companion's third outside seam: the ride's
 * playlist plays there, so the rider's Premium applies and there are no ads
 * (ADR 0001), and its media session says what is playing and takes play,
 * pause and skip. Faked in tests.
 */
interface YouTubePlayer {
    /** Asks YouTube's TV app to play the playlist [playlistId] from the start; false when it couldn't be asked. */
    fun open(playlistId: String): Boolean

    /**
     * What YouTube's media session shows right now, read afresh on each call
     * since the session says nothing during steady playback; null while it
     * has none (between videos, or with the Onn asleep). The session is
     * recreated on every video change and first shows a blank title.
     */
    fun session(): MediaSessionState?

    /** Plays the video from where it paused; does nothing without a session. */
    fun play()

    /** Pauses the video, holding its position; does nothing without a session. */
    fun pause()

    /** Moves on to the next video in the playlist; does nothing without a session. */
    fun skipToNext()
}

/**
 * YouTube's media session as read once: the video's [title] and [channel]
 * (no video ID; the channel sometimes has a trailing space), how far it has
 * played, its length, which for a live stream is its DVR window, and whether
 * it is [playing].
 */
data class MediaSessionState(
    val title: String,
    val channel: String,
    val positionMillis: Long,
    val durationMillis: Long,
    val playing: Boolean,
) {
    /** Whether [other] reads as the same video: the session carries no video ID, so title and channel stand for one. */
    fun sameVideo(other: MediaSessionState) = title == other.title && channel == other.channel
}
