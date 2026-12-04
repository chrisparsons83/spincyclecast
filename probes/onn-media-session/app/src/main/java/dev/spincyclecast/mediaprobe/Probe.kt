package dev.spincyclecast.mediaprobe

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log

/**
 * Throwaway probe for the ticket "Test YouTube's media session and live-stream playlists
 * on the Onn device". Logs everything YouTube's TV app puts in its media session, and
 * when each callback arrives, under logcat tag MediaProbe.
 */
object Probe {
    const val TAG = "MediaProbe"
    const val YOUTUBE_TV = "com.google.android.youtube.tv"

    private val main = Handler(Looper.getMainLooper())
    private val watched = mutableMapOf<android.media.session.MediaSession.Token, MediaController.Callback>()
    private var sessionsListener: MediaSessionManager.OnActiveSessionsChangedListener? = null
    private var lastStateAt = 0L
    private var stateCount = 0L

    /** Logcat truncates long entries, so multi-line messages go out a line at a time. */
    fun log(msg: String) = msg.lines().forEach { Log.i(TAG, it) }

    private fun listener(ctx: Context) = ComponentName(ctx, ProbeListener::class.java)
    private fun msm(ctx: Context) = ctx.getSystemService(MediaSessionManager::class.java)

    /** Active sessions, fetched fresh. Null if the listener permission is missing. */
    fun sessions(ctx: Context): List<MediaController>? = try {
        msm(ctx).getActiveSessions(listener(ctx))
    } catch (e: SecurityException) {
        Log.e(TAG, "getActiveSessions refused: notification listener not allowed", e)
        null
    }

    fun youtube(ctx: Context): MediaController? {
        val all = sessions(ctx) ?: return null
        return all.firstOrNull { it.packageName == YOUTUBE_TV }
            .also { if (it == null) Log.w(TAG, "no YouTube TV session; active: ${all.map { c -> c.packageName }}") }
    }

    fun watch(ctx: Context) {
        if (sessionsListener != null) return
        val l = MediaSessionManager.OnActiveSessionsChangedListener { list -> onSessions(list ?: emptyList()) }
        try {
            msm(ctx).addOnActiveSessionsChangedListener(l, listener(ctx), main)
            sessionsListener = l
            Log.i(TAG, "watching active sessions")
            onSessions(sessions(ctx) ?: emptyList())
        } catch (e: SecurityException) {
            Log.e(TAG, "addOnActiveSessionsChangedListener refused", e)
        }
    }

    private fun onSessions(list: List<MediaController>) {
        Log.i(TAG, "active sessions changed: ${list.map { "${it.packageName} tag=${it.tag}" }}")
        for (c in list) {
            if (watched.containsKey(c.sessionToken)) continue
            val cb = object : MediaController.Callback() {
                override fun onMetadataChanged(metadata: MediaMetadata?) {
                    log("[${c.packageName}] onMetadataChanged\n${describe(metadata)}")
                }
                override fun onPlaybackStateChanged(state: PlaybackState?) {
                    val now = SystemClock.elapsedRealtime()
                    val gap = if (lastStateAt == 0L) "first" else "${now - lastStateAt} ms since last"
                    lastStateAt = now
                    stateCount++
                    Log.i(TAG, "[${c.packageName}] onPlaybackStateChanged #$stateCount ($gap) ${describe(state)}")
                }
                override fun onQueueChanged(queue: MutableList<android.media.session.MediaSession.QueueItem>?) {
                    Log.i(TAG, "[${c.packageName}] onQueueChanged size=${queue?.size} " +
                        queue?.take(10)?.joinToString { "${it.queueId}:${it.description.mediaId}:${it.description.title}" })
                }
                override fun onQueueTitleChanged(title: CharSequence?) {
                    Log.i(TAG, "[${c.packageName}] onQueueTitleChanged $title")
                }
                override fun onExtrasChanged(extras: Bundle?) {
                    Log.i(TAG, "[${c.packageName}] onExtrasChanged ${describe(extras)}")
                }
                override fun onSessionEvent(event: String, extras: Bundle?) {
                    Log.i(TAG, "[${c.packageName}] onSessionEvent $event ${describe(extras)}")
                }
                override fun onSessionDestroyed() {
                    Log.i(TAG, "[${c.packageName}] onSessionDestroyed")
                    watched.remove(c.sessionToken)
                }
            }
            c.registerCallback(cb, main)
            watched[c.sessionToken] = cb
            Log.i(TAG, "attached to ${c.packageName}")
            dump(c)
        }
    }

    fun dump(c: MediaController) {
        log(buildString {
            appendLine("=== DUMP ${c.packageName} tag=${c.tag} flags=${c.flags}")
            appendLine("ratingType=${c.ratingType} sessionActivity=${c.sessionActivity}")
            appendLine("playbackInfo type=${c.playbackInfo?.playbackType} vol=${c.playbackInfo?.currentVolume}/${c.playbackInfo?.maxVolume}")
            appendLine("extras=${describe(c.extras)}")
            appendLine("queueTitle=${c.queueTitle} queueSize=${c.queue?.size}")
            c.queue?.take(10)?.forEach { appendLine("  queue ${it.queueId}: id=${it.description.mediaId} uri=${it.description.mediaUri} title=${it.description.title}") }
            appendLine("playbackState=${describe(c.playbackState)}")
            append("metadata:\n${describe(c.metadata)}")
        })
    }

    fun describe(m: MediaMetadata?): String {
        if (m == null) return "  (null metadata)"
        return buildString {
            for (key in m.keySet().sorted()) {
                val text = m.getText(key)
                val bmp = if (text == null) m.getBitmap(key) else null
                val rating = if (text == null && bmp == null) m.getRating(key) else null
                val v = when {
                    text != null -> "\"$text\""
                    bmp != null -> "Bitmap ${bmp.width}x${bmp.height}"
                    rating != null -> "Rating $rating"
                    else -> "long ${m.getLong(key)}"
                }
                appendLine("  $key = $v")
            }
            val d = m.description
            append("  description: mediaId=${d.mediaId} mediaUri=${d.mediaUri} iconUri=${d.iconUri} extras=${describe(d.extras)}")
        }
    }

    fun describe(s: PlaybackState?): String {
        if (s == null) return "(null state)"
        val sinceUpdate = SystemClock.elapsedRealtime() - s.lastPositionUpdateTime
        return "state=${stateName(s.state)} pos=${s.position}ms speed=${s.playbackSpeed} " +
            "buffered=${s.bufferedPosition} lastUpdate=${sinceUpdate}ms ago activeQueueItemId=${s.activeQueueItemId} " +
            "actions=[${actionNames(s.actions)}] custom=${s.customActions.map { it.action }} " +
            "error=${s.errorMessage} extras=${describe(s.extras)}"
    }

    fun describe(b: Bundle?): String {
        if (b == null) return "null"
        return b.keySet().joinToString(prefix = "{", postfix = "}") { k ->
            @Suppress("DEPRECATION") "$k=${b.get(k)}"
        }
    }

    private fun stateName(s: Int) = when (s) {
        PlaybackState.STATE_NONE -> "NONE"
        PlaybackState.STATE_STOPPED -> "STOPPED"
        PlaybackState.STATE_PAUSED -> "PAUSED"
        PlaybackState.STATE_PLAYING -> "PLAYING"
        PlaybackState.STATE_FAST_FORWARDING -> "FAST_FORWARDING"
        PlaybackState.STATE_REWINDING -> "REWINDING"
        PlaybackState.STATE_BUFFERING -> "BUFFERING"
        PlaybackState.STATE_ERROR -> "ERROR"
        PlaybackState.STATE_CONNECTING -> "CONNECTING"
        PlaybackState.STATE_SKIPPING_TO_PREVIOUS -> "SKIPPING_TO_PREVIOUS"
        PlaybackState.STATE_SKIPPING_TO_NEXT -> "SKIPPING_TO_NEXT"
        PlaybackState.STATE_SKIPPING_TO_QUEUE_ITEM -> "SKIPPING_TO_QUEUE_ITEM"
        else -> "UNKNOWN($s)"
    }

    private val actions = listOf(
        PlaybackState.ACTION_STOP to "STOP",
        PlaybackState.ACTION_PAUSE to "PAUSE",
        PlaybackState.ACTION_PLAY to "PLAY",
        PlaybackState.ACTION_REWIND to "REWIND",
        PlaybackState.ACTION_SKIP_TO_PREVIOUS to "SKIP_TO_PREVIOUS",
        PlaybackState.ACTION_SKIP_TO_NEXT to "SKIP_TO_NEXT",
        PlaybackState.ACTION_FAST_FORWARD to "FAST_FORWARD",
        PlaybackState.ACTION_SET_RATING to "SET_RATING",
        PlaybackState.ACTION_SEEK_TO to "SEEK_TO",
        PlaybackState.ACTION_PLAY_PAUSE to "PLAY_PAUSE",
        PlaybackState.ACTION_PLAY_FROM_MEDIA_ID to "PLAY_FROM_MEDIA_ID",
        PlaybackState.ACTION_PLAY_FROM_SEARCH to "PLAY_FROM_SEARCH",
        PlaybackState.ACTION_SKIP_TO_QUEUE_ITEM to "SKIP_TO_QUEUE_ITEM",
        PlaybackState.ACTION_PLAY_FROM_URI to "PLAY_FROM_URI",
        PlaybackState.ACTION_PREPARE to "PREPARE",
        PlaybackState.ACTION_PREPARE_FROM_MEDIA_ID to "PREPARE_FROM_MEDIA_ID",
        PlaybackState.ACTION_PREPARE_FROM_SEARCH to "PREPARE_FROM_SEARCH",
        PlaybackState.ACTION_PREPARE_FROM_URI to "PREPARE_FROM_URI",
        PlaybackState.ACTION_SET_PLAYBACK_SPEED to "SET_PLAYBACK_SPEED",
    )

    private fun actionNames(bits: Long) =
        actions.filter { bits and it.first != 0L }.joinToString { it.second } + " (0x${bits.toString(16)})"
}
