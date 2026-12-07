package com.spincyclecast.tv

/**
 * YouTube's TV app, faked: it records each playlist it is asked to open, and
 * opens none while [installed] is false. Its media session behaves as the
 * real one does on the Onn: [startVideo] recreates the session, which is
 * briefly gone and then shows a blank title before the real one; a live
 * stream reports its DVR window as its duration; the position only moves
 * when the test says, and is read by polling. Transport controls play,
 * pause and skip through the videos given to [queue], and are lost while
 * there is no session; a new video starts playing whatever was asked before.
 */
class FakeYouTubePlayer : YouTubePlayer {
    /** Every playlist opened, in order. */
    val opened = mutableListOf<String>()

    /** False makes every open fail, as with YouTube's TV app missing or the overlay permission not granted. */
    var installed = true

    /** Every transport control sent, in order: "play", "pause" or "skip". */
    val controls = mutableListOf<String>()

    /** The videos skipping moves through, the one playing first. */
    private val upNext = ArrayDeque<FakeVideo>()

    @Volatile
    private var session: MediaSessionState? = null

    /** The session as it first reads after being recreated. */
    private val blank = MediaSessionState(title = "", channel = "", positionMillis = 0, durationMillis = 0, playing = false)

    @Volatile
    var playing: Boolean = false
        private set

    override fun open(playlistId: String): Boolean {
        if (!installed) return false
        opened += playlistId
        return true
    }

    override fun session(): MediaSessionState? = session?.copy(playing = playing)

    override fun play() {
        controls += "play"
        if (session != null) playing = true
    }

    override fun pause() {
        controls += "pause"
        if (session != null) playing = false
    }

    override fun skipToNext() {
        controls += "skip"
        upNext.removeFirstOrNull()
        upNext.firstOrNull()?.let { startVideo(it) }
    }

    /** The videos the playlist plays from here, in order; the first starts playing. */
    fun queue(vararg videos: FakeVideo) {
        upNext.clear()
        upNext.addAll(videos)
        videos.firstOrNull()?.let { startVideo(it) }
    }

    /**
     * Moves on to [video] at [fromSecond], recreating the session as a video
     * change does; [noSession] and [blankSession] hold it in the moments
     * between.
     */
    fun startVideo(video: FakeVideo, fromSecond: Int = 0) {
        session = null
        session = blank
        session = MediaSessionState(video.title, video.channel, fromSecond * 1000L, video.durationSeconds * 1000L, playing = true)
        playing = true
    }

    /** The session reads as recreated and still blank, as it does for a moment on every video change. */
    fun blankSession() {
        session = blank
    }

    /** No session at all, as between videos or with the Onn asleep. */
    fun noSession() {
        session = null
    }

    /** Playback has reached [second] of the video playing. */
    fun seekTo(second: Int) {
        session = session?.copy(positionMillis = second * 1000L)
    }
}

/**
 * A video as YouTube's media session shows it: its channel, sometimes with a
 * trailing space, and its length, or for a live stream its DVR window.
 */
data class FakeVideo(val title: String, val channel: String, val durationSeconds: Int)
