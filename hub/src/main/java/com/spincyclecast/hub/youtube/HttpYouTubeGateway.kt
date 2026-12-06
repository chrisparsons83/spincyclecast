package com.spincyclecast.hub.youtube

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Duration
import java.time.Instant
import java.time.format.DateTimeParseException

/**
 * The real YouTube Data API v3, called with the rider's access token for the
 * `youtube` scope. [accessToken] is null when the rider isn't signed in; a
 * token the API refuses is handed to [onTokenRefused] so the next call fetches
 * a fresh one.
 */
class HttpYouTubeGateway(
    private val accessToken: suspend () -> String?,
    private val onTokenRefused: suspend (String) -> Unit,
    /** Sends a GET with a bearer token; tests answer with canned JSON. */
    private val transport: YouTubeTransport = UrlConnectionTransport,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : YouTubeGateway {

    override suspend fun subscriptions(): List<Channel> {
        val subscribed = mutableListOf<Pair<String, String>>()
        var pageToken: String? = null
        do {
            val page = get("subscriptions", "part" to "snippet", "mine" to "true", MAX_RESULTS, "pageToken" to pageToken)
            for (item in page.items()) {
                val snippet = item.getJSONObject("snippet")
                subscribed += snippet.getJSONObject("resourceId").getString("channelId") to snippet.getString("title")
            }
            pageToken = page.optStringOrNull("nextPageToken")
        } while (pageToken != null)

        val uploads = mutableMapOf<String, String>()
        for (batch in subscribed.map { it.first }.chunked(BATCH_SIZE)) {
            val page = get("channels", "part" to "contentDetails", "id" to batch.joinToString(","), MAX_RESULTS)
            for (item in page.items()) {
                uploads[item.getString("id")] =
                    item.getJSONObject("contentDetails").getJSONObject("relatedPlaylists").getString("uploads")
            }
        }
        return subscribed.mapNotNull { (id, title) -> uploads[id]?.let { Channel(id, title, it) } }
    }

    override suspend fun channel(channelId: String): Channel? =
        get("channels", "part" to "snippet,contentDetails", "id" to channelId).items().firstOrNull()?.let { item ->
            Channel(
                id = item.getString("id"),
                title = item.getJSONObject("snippet").getString("title"),
                uploadsPlaylistId = item.getJSONObject("contentDetails").getJSONObject("relatedPlaylists").getString("uploads"),
            )
        }

    override suspend fun playlistItems(playlistId: String, pageToken: String?): PlaylistPage {
        val page = try {
            get(
                "playlistItems", "part" to "contentDetails", "playlistId" to playlistId, MAX_RESULTS,
                "pageToken" to pageToken,
            )
        } catch (_: NotFound) {
            // The API answers playlistNotFound for the uploads of a channel that never uploaded.
            return PlaylistPage(emptyList(), nextPageToken = null)
        }
        val items = page.items().mapNotNull { item ->
            val details = item.getJSONObject("contentDetails")
            // A private or deleted video has no publish time; it can't be played anyway.
            val published = details.optStringOrNull("videoPublishedAt") ?: return@mapNotNull null
            PlaylistItem(details.getString("videoId"), parseInstant(published))
        }
        return PlaylistPage(items, page.optStringOrNull("nextPageToken"))
    }

    override suspend fun ownPlaylists(): List<Playlist> {
        val playlists = mutableListOf<Playlist>()
        var pageToken: String? = null
        do {
            val page = get("playlists", "part" to "snippet,contentDetails", "mine" to "true", MAX_RESULTS, "pageToken" to pageToken)
            playlists += page.items().map { item ->
                Playlist(
                    id = item.getString("id"),
                    title = item.getJSONObject("snippet").getString("title"),
                    videoCount = item.getJSONObject("contentDetails").optInt("itemCount"),
                )
            }
            pageToken = page.optStringOrNull("nextPageToken")
        } while (pageToken != null)
        return playlists
    }

    override suspend fun likedVideos(pageToken: String?): VideoPage {
        val page = get(
            "videos", "part" to VIDEO_PARTS, "myRating" to "like", MAX_RESULTS, "pageToken" to pageToken,
        )
        return VideoPage(page.items().map { it.toVideoDetails() }, page.optStringOrNull("nextPageToken"))
    }

    override suspend fun search(query: String, channelId: String?, pageToken: String?): SearchPage {
        val page = get(
            "search", "part" to "id", "type" to "video", "q" to query, "channelId" to channelId, MAX_RESULTS,
            "pageToken" to pageToken,
        )
        return SearchPage(
            page.items().mapNotNull { it.getJSONObject("id").optStringOrNull("videoId") },
            page.optStringOrNull("nextPageToken"),
        )
    }

    override suspend fun liveStream(channelId: String): VideoDetails? {
        val page = get(
            "search", "part" to "id", "type" to "video", "eventType" to "live", "channelId" to channelId, "maxResults" to "1",
        )
        val videoId = page.items().firstNotNullOfOrNull { it.getJSONObject("id").optStringOrNull("videoId") } ?: return null
        return videoDetails(listOf(videoId)).firstOrNull()
    }

    override suspend fun videoDetails(videoIds: List<String>): List<VideoDetails> =
        videoIds.distinct().chunked(BATCH_SIZE).flatMap { batch ->
            val page = get("videos", "part" to VIDEO_PARTS, "id" to batch.joinToString(","), MAX_RESULTS)
            try {
                page.items().map { it.toVideoDetails() }
            } catch (error: JSONException) {
                throw IOException("YouTube videos answered without a field a video needs", error)
            }
        }

    override suspend fun createPrivatePlaylist(title: String): String {
        val playlist = JSONObject()
            .put("snippet", JSONObject().put("title", title))
            .put("status", JSONObject().put("privacyStatus", "private"))
        return send("POST", "playlists", playlist, "part" to "snippet,status").optStringOrNull("id")
            ?: throw IOException("YouTube playlists answered without the new playlist's id")
    }

    override suspend fun addToPlaylist(playlistId: String, videoId: String) {
        val item = JSONObject().put(
            "snippet",
            JSONObject()
                .put("playlistId", playlistId)
                .put("resourceId", JSONObject().put("kind", "youtube#video").put("videoId", videoId)),
        )
        send("POST", "playlistItems", item, "part" to "snippet")
    }

    override suspend fun deletePlaylist(playlistId: String) {
        try {
            send("DELETE", "playlists", body = null, "id" to playlistId)
        } catch (_: NotFound) {
            // Already gone, as the rider may have deleted it in YouTube.
        }
    }

    private suspend fun get(resource: String, vararg query: Pair<String, String?>): JSONObject =
        send("GET", resource, body = null, *query)

    /** Sends [method] to [resource] with [body] as JSON; an answer with no body reads as an empty object. */
    private suspend fun send(method: String, resource: String, body: JSONObject?, vararg query: Pair<String, String?>): JSONObject {
        val token = accessToken() ?: throw YouTubeSignInNeeded()
        val url = buildString {
            append(API_ROOT).append(resource).append('?')
            query.filter { it.second != null }.joinTo(this, "&") { (key, value) ->
                "$key=${URLEncoder.encode(value, Charsets.UTF_8.name())}"
            }
        }
        val response = withContext(ioDispatcher) { transport.send(YouTubeRequest(method, url, body?.toString()), token) }
        when (response.code) {
            HttpURLConnection.HTTP_OK -> Unit
            HttpURLConnection.HTTP_NO_CONTENT -> return JSONObject()
            HttpURLConnection.HTTP_UNAUTHORIZED -> {
                onTokenRefused(token)
                throw YouTubeSignInNeeded()
            }
            HttpURLConnection.HTTP_NOT_FOUND -> throw NotFound(resource)
            HttpURLConnection.HTTP_FORBIDDEN if resource == "search" && response.reason() == "quotaExceeded" ->
                throw SearchLimitReached()
            else -> throw IOException("YouTube $resource answered ${response.code}")
        }
        return try {
            JSONObject(response.body)
        } catch (error: JSONException) {
            throw IOException("YouTube $resource answered with unreadable JSON", error)
        }
    }

    /** The first reason the API gave for refusing, such as `quotaExceeded`. */
    private fun YouTubeResponse.reason(): String? = try {
        JSONObject(body).optJSONObject("error")?.optJSONArray("errors")?.optJSONObject(0)?.optStringOrNull("reason")
    } catch (_: JSONException) {
        null
    }

    private fun JSONObject.items(): List<JSONObject> {
        val items = optJSONArray("items") ?: return emptyList()
        return (0 until items.length()).map { items.getJSONObject(it) }
    }

    private fun JSONObject.toVideoDetails(): VideoDetails {
        val snippet = getJSONObject("snippet")
        val contentDetails = getJSONObject("contentDetails")
        return VideoDetails(
            id = getString("id"),
            title = snippet.getString("title"),
            channelId = snippet.getString("channelId"),
            channelTitle = snippet.getString("channelTitle"),
            publishedAt = parseInstant(snippet.getString("publishedAt")),
            durationSeconds = parseDurationSeconds(contentDetails.optString("duration")),
            broadcast = when (snippet.optString("liveBroadcastContent")) {
                "live" -> Broadcast.Live
                "upcoming" -> Broadcast.Upcoming
                else -> Broadcast.None
            },
            privacy = when (optJSONObject("status")?.optString("privacyStatus")) {
                "private" -> Privacy.Private
                "unlisted" -> Privacy.Unlisted
                else -> Privacy.Public
            },
            regionRestriction = contentDetails.optJSONObject("regionRestriction")?.let { restriction ->
                RegionRestriction(
                    allowed = restriction.optJSONArray("allowed")?.strings(),
                    blocked = restriction.optJSONArray("blocked")?.strings().orEmpty(),
                )
            },
        )
    }

    private fun JSONArray.strings(): Set<String> = (0 until length()).map { getString(it) }.toSet()

    private fun JSONObject.optStringOrNull(key: String): String? = if (has(key) && !isNull(key)) getString(key) else null

    private fun parseInstant(text: String): Instant = try {
        Instant.parse(text)
    } catch (error: DateTimeParseException) {
        throw IOException("YouTube sent an unreadable time: $text", error)
    }

    companion object {
        private const val API_ROOT = "https://www.googleapis.com/youtube/v3/"

        /** What a video's details are read from: title and channel, length and live status, privacy. */
        private const val VIDEO_PARTS = "snippet,contentDetails,status"

        /** The API's most ids per call and items per page. */
        private const val BATCH_SIZE = 50

        /** Asks for as many items per page as the API gives. */
        private val MAX_RESULTS = "maxResults" to BATCH_SIZE.toString()

        /**
         * An ISO 8601 length such as `PT1H2M3S`, or `P1DT2H` for a long one;
         * a live stream's `P0D`, or none at all, is zero.
         */
        fun parseDurationSeconds(text: String): Int = try {
            if (text.isEmpty()) 0 else Duration.parse(text).seconds.toInt()
        } catch (_: DateTimeParseException) {
            0
        }
    }
}

/** One HTTP request to the API: GET, POST or DELETE, with a JSON [body] for a POST. */
data class YouTubeRequest(val method: String, val url: String, val body: String? = null)

/** One HTTP answer: its status code and body. */
data class YouTubeResponse(val code: Int, val body: String)

/** Sends a request with a bearer token. */
fun interface YouTubeTransport {
    fun send(request: YouTubeRequest, accessToken: String): YouTubeResponse
}

private object UrlConnectionTransport : YouTubeTransport {
    override fun send(request: YouTubeRequest, accessToken: String): YouTubeResponse {
        val connection = URL(request.url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = request.method
            connection.setRequestProperty("Authorization", "Bearer $accessToken")
            connection.setRequestProperty("Accept", "application/json")
            connection.connectTimeout = TIMEOUT_MILLIS
            connection.readTimeout = TIMEOUT_MILLIS
            if (request.body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.outputStream.use { it.write(request.body.toByteArray(Charsets.UTF_8)) }
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            return YouTubeResponse(code, body)
        } finally {
            connection.disconnect()
        }
    }

    private const val TIMEOUT_MILLIS = 15_000
}

/** The API couldn't find what was asked for. */
private class NotFound(resource: String) : IOException("YouTube $resource answered 404")
