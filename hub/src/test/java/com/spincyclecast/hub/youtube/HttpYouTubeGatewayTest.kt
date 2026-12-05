package com.spincyclecast.hub.youtube

import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * The real gateway reads the Data API's JSON. Answers here are trimmed copies
 * of the API's documented responses; the real API is checked by hand.
 */
@RunWith(RobolectricTestRunner::class)
class HttpYouTubeGatewayTest {

    private val dispatcher = StandardTestDispatcher()
    private val requested = mutableListOf<String>()

    private fun gateway(token: String? = "token", refused: MutableList<String> = mutableListOf(), answer: (String) -> YouTubeResponse) =
        HttpYouTubeGateway(
            accessToken = { token },
            onTokenRefused = { refused += it },
            transport = { url, _ -> requested += url; answer(url) },
            ioDispatcher = dispatcher,
        )

    @Test
    fun `subscriptions are read across pages with each channel's uploads playlist`() = runTest(dispatcher) {
        val gateway = gateway { url ->
            when {
                "subscriptions" in url && "pageToken" !in url -> ok(
                    """{"nextPageToken":"P2","items":[{"snippet":{"title":"Chess Club","resourceId":{"channelId":"UCchess"}}}]}""",
                )
                "subscriptions" in url -> ok(
                    """{"items":[{"snippet":{"title":"Biathlon World","resourceId":{"channelId":"UCbiathlon"}}}]}""",
                )
                "channels" in url -> ok(
                    """{"items":[
                        {"id":"UCbiathlon","contentDetails":{"relatedPlaylists":{"uploads":"UUbiathlon"}}},
                        {"id":"UCchess","contentDetails":{"relatedPlaylists":{"uploads":"UUchess"}}}]}""",
                )
                else -> error(url)
            }
        }

        assertEquals(
            listOf(Channel("UCchess", "Chess Club", "UUchess"), Channel("UCbiathlon", "Biathlon World", "UUbiathlon")),
            gateway.subscriptions(),
        )
        assertEquals(1, requested.count { "channels" in it && "id=UCchess%2CUCbiathlon" in it })
    }

    @Test
    fun `playlist items skip private and deleted videos, and video details read length and live status`() = runTest(dispatcher) {
        val gateway = gateway { url ->
            when {
                "playlistItems" in url -> ok(
                    """{"nextPageToken":"N","items":[
                        {"contentDetails":{"videoId":"v1","videoPublishedAt":"2026-12-04T10:00:00Z"}},
                        {"contentDetails":{"videoId":"gone"}}]}""",
                )
                "videos" in url -> ok(
                    """{"items":[
                        {"id":"v1","snippet":{"title":"Rook endgames","channelId":"UCchess","channelTitle":"Chess Club",
                          "publishedAt":"2026-12-04T10:00:00Z","liveBroadcastContent":"none"},"contentDetails":{"duration":"PT1H2M3S"}},
                        {"id":"v2","snippet":{"title":"Sprint","channelId":"UCb","channelTitle":"Biathlon World",
                          "publishedAt":"2026-12-05T09:00:00Z","liveBroadcastContent":"live"},"contentDetails":{"duration":"P0D"}}]}""",
                )
                else -> error(url)
            }
        }

        assertEquals(
            PlaylistPage(listOf(PlaylistItem("v1", Instant.parse("2026-12-04T10:00:00Z"))), "N"),
            gateway.playlistItems("UUchess"),
        )
        val (endgames, sprint) = gateway.videoDetails(listOf("v1", "v2"))
        assertEquals(3723, endgames.durationSeconds)
        assertEquals(Broadcast.None, endgames.broadcast)
        assertEquals(0, sprint.durationSeconds)
        assertEquals(Broadcast.Live, sprint.broadcast)
    }

    @Test
    fun `video details are fetched 50 ids at a time`() = runTest(dispatcher) {
        val gateway = gateway { ok("""{"items":[]}""") }

        gateway.videoDetails((1..120).map { "v$it" })

        assertEquals(3, requested.count { "videos" in it })
    }

    @Test
    fun `no token or a refused token means signing in, and other refusals are failures`() = runTest(dispatcher) {
        assertFailsWith<YouTubeSignInNeeded> { gateway(token = null) { error("not called") }.subscriptions() }

        val refused = mutableListOf<String>()
        assertFailsWith<YouTubeSignInNeeded> {
            gateway(refused = refused) { YouTubeResponse(401, "") }.subscriptions()
        }
        assertEquals(listOf("token"), refused)

        assertFailsWith<IOException> { gateway { YouTubeResponse(403, """{"error":{}}""") }.subscriptions() }
    }

    @Test
    fun `an uploads playlist the API can't find, as for a channel that never uploaded, reads as empty`() = runTest(dispatcher) {
        val notFound = """{"error":{"code":404,"errors":[{"reason":"playlistNotFound"}]}}"""
        val page = gateway { YouTubeResponse(404, notFound) }.playlistItems("UUempty")

        assertEquals(PlaylistPage(emptyList(), nextPageToken = null), page)
    }

    private fun ok(body: String) = YouTubeResponse(200, body)
}
