package com.spincyclecast.tv

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log

/**
 * YouTube's TV app on the Onn. Opens playlists with a `VIEW` intent for the
 * playlist's URL, from the TV Companion's background service; Android lets a
 * background app start an activity only while it holds the overlay
 * permission, so without it nothing is opened.
 *
 * Reads and drives YouTube's media session through `MediaSessionManager`,
 * which needs [MediaSessionListener] allowed as a notification listener.
 * YouTube recreates its session on every video change, so the session in
 * hand is looked up again whenever the active session list changes.
 */
class AndroidYouTubePlayer(private val context: Context) : YouTubePlayer {
    private val sessions = context.getSystemService(MediaSessionManager::class.java)
    private val listener = ComponentName(context, MediaSessionListener::class.java)

    /** YouTube's current session; null when it has none, or before the listener is allowed. */
    @Volatile
    private var youTube: MediaController? = null

    private var watching = false

    /** Whether the missing listener has been logged, so a ride polling at 1 Hz says it once. */
    private var warned = false

    private val onSessionsChanged = MediaSessionManager.OnActiveSessionsChangedListener { active ->
        youTube = active.orEmpty().firstOrNull { it.packageName == YOUTUBE_TV_PACKAGE }
    }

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

    override fun session(): MediaSessionState? {
        val controller = attached() ?: return null
        val metadata = controller.metadata ?: return null
        // The system extrapolates the position from the last state change, so it is current when read.
        val state = controller.playbackState ?: return null
        return MediaSessionState(
            title = metadata.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty(),
            channel = metadata.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty(),
            positionMillis = state.position,
            durationMillis = metadata.getLong(MediaMetadata.METADATA_KEY_DURATION),
            playing = state.state == PlaybackState.STATE_PLAYING,
        )
    }

    override fun play() {
        attached()?.transportControls?.play()
    }

    override fun pause() {
        attached()?.transportControls?.pause()
    }

    override fun skipToNext() {
        attached()?.transportControls?.skipToNext()
    }

    /**
     * YouTube's session, starting to follow the active session list the first
     * time; null while there is none or the listener isn't allowed.
     */
    @Synchronized
    private fun attached(): MediaController? {
        if (!watching) {
            try {
                sessions.addOnActiveSessionsChangedListener(onSessionsChanged, listener, Handler(Looper.getMainLooper()))
                onSessionsChanged.onActiveSessionsChanged(sessions.getActiveSessions(listener))
                watching = true
            } catch (e: SecurityException) {
                if (!warned) Log.w(LOG_TAG, "The notification listener isn't allowed, so YouTube's session can't be read", e)
                warned = true
                return null
            }
        }
        return youTube
    }

    private companion object {
        const val YOUTUBE_TV_PACKAGE = "com.google.android.youtube.tv"
        const val PLAYLIST_URL = "https://www.youtube.com/playlist?list="
    }
}
