package com.spincyclecast.tv

/**
 * YouTube's own TV app, the TV Companion's third outside seam: the ride's
 * playlist plays there, so the rider's Premium applies and there are no ads
 * (ADR 0001). Faked in tests.
 */
interface YouTubePlayer {
    /** Asks YouTube's TV app to play the playlist [playlistId] from the start; false when it couldn't be asked. */
    fun open(playlistId: String): Boolean
}
