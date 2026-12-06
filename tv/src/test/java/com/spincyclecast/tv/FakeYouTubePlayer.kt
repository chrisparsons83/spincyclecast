package com.spincyclecast.tv

/** YouTube's TV app, faked: it records each playlist it is asked to open, and opens none while [installed] is false. */
class FakeYouTubePlayer : YouTubePlayer {
    /** Every playlist opened, in order. */
    val opened = mutableListOf<String>()

    /** False makes every open fail, as with YouTube's TV app missing or the overlay permission not granted. */
    var installed = true

    override fun open(playlistId: String): Boolean {
        if (!installed) return false
        opened += playlistId
        return true
    }
}
