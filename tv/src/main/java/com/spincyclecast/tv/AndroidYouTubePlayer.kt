package com.spincyclecast.tv

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.util.Log

/**
 * Opens playlists in YouTube's TV app with a `VIEW` intent for the playlist's
 * URL, from the TV Companion's background service. Android lets a background
 * app start an activity only while it holds the overlay permission, so
 * without it nothing is opened.
 */
class AndroidYouTubePlayer(private val context: Context) : YouTubePlayer {
    override fun open(playlistId: String): Boolean {
        if (!Settings.canDrawOverlays(context)) {
            Log.w(LOG_TAG, "No overlay permission, so YouTube can't be opened from the background")
            return false
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(PLAYLIST_URL + Uri.encode(playlistId)))
            .setPackage(YOUTUBE_TV_PACKAGE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            true
        } catch (e: ActivityNotFoundException) {
            Log.e(LOG_TAG, "YouTube's TV app isn't installed", e)
            false
        }
    }

    private companion object {
        const val YOUTUBE_TV_PACKAGE = "com.google.android.youtube.tv"
        const val PLAYLIST_URL = "https://www.youtube.com/playlist?list="
    }
}
