package com.spincyclecast.hub.youtube

import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowLog
import java.io.IOException
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The real gateway reads the Data API's JSON. Answers here are trimmed copies
 * of the API's documented responses; the real API is checked by hand.
 */
@RunWith(RobolectricTestRunner::class)
class HttpYouTubeGatewayTest {

    private val dispatcher = StandardTestDispatcher()
    private val requested = mutableListOf<String>()
    private val sent = mutableListOf<YouTubeRequest>()

    private fun gateway(token: String? = "token", refused: MutableList<String> = mutableListOf(), answer: (String) -> YouTubeResponse) =
        HttpYouTubeGateway(
            accessToken = { token },
            onTokenRefused = { refused += it },
            transport = { request, _ ->
                requested += request.url
                sent += request
                answer(request.url)
            },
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
    fun `video details read privacy and region limits, and ignore embeddable`() = runTest(dispatcher) {
        fun video(id: String, status: String, regionRestriction: String = "") = """
            {"id":"$id","snippet":{"title":"$id","channelId":"UCc","channelTitle":"C","publishedAt":"2026-12-04T10:00:00Z",
              "liveBroadcastContent":"none"},"contentDetails":{"duration":"PT30M"$regionRestriction},"status":$status}"""
        val gateway = gateway {
            ok(
                """{"items":[
                ${video("public", """{"privacyStatus":"public","embeddable":false}""")},
                ${video("unlisted", """{"privacyStatus":"unlisted"}""")},
                ${video("private", """{"privacyStatus":"private"}""")},
                ${video("blocked", """{"privacyStatus":"public"}""", ""","regionRestriction":{"blocked":["US","GB"]}""")},
                ${video("allowed", """{"privacyStatus":"public"}""", ""","regionRestriction":{"allowed":["DE"]}""")}]}""",
            )
        }

        val details = gateway.videoDetails(listOf("public", "unlisted", "private", "blocked", "allowed")).associateBy { it.id }

        assertEquals(listOf(Privacy.Public, Privacy.Unlisted, Privacy.Private), listOf("public", "unlisted", "private").map { details.getValue(it).privacy })
        assertEquals(null, details.getValue("public").regionRestriction)
        assertEquals(RegionRestriction(blocked = setOf("US", "GB")), details.getValue("blocked").regionRestriction)
        assertEquals(RegionRestriction(allowed = setOf("DE")), details.getValue("allowed").regionRestriction)
        assertTrue("part=snippet%2CcontentDetails%2Cstatus" in requested.single())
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

    @Test
    fun `a channel is looked up by id with its uploads playlist, and an unknown one is null`() = runTest(dispatcher) {
        val gateway = gateway { url ->
            if ("id=UCpuzzles" in url) {
                ok(
                    """{"items":[{"id":"UCpuzzles","snippet":{"title":"Puzzle Rush"},
                        "contentDetails":{"relatedPlaylists":{"uploads":"UUpuzzles"}}}]}""",
                )
            } else {
                ok("""{"items":[]}""")
            }
        }

        assertEquals(Channel("UCpuzzles", "Puzzle Rush", "UUpuzzles"), gateway.channel("UCpuzzles"))
        assertNull(gateway.channel("UCgone"))
    }

    @Test
    fun `own playlists are read across pages, and Liked is the rider's liked videos with their details`() = runTest(dispatcher) {
        val gateway = gateway { url ->
            when {
                "playlists" in url && "pageToken" !in url -> ok(
                    """{"nextPageToken":"P2","items":[{"id":"PL1","snippet":{"title":"Ride favourites"},"contentDetails":{"itemCount":12}}]}""",
                )
                "playlists" in url -> ok("""{"items":[{"id":"PL2","snippet":{"title":"Biathlon"},"contentDetails":{"itemCount":0}}]}""")
                "videos" in url -> ok(
                    """{"nextPageToken":"L2","items":[
                        {"id":"v1","snippet":{"title":"Rook endgames","channelId":"UCchess","channelTitle":"Chess Club",
                          "publishedAt":"2026-12-04T10:00:00Z","liveBroadcastContent":"none"},
                          "contentDetails":{"duration":"PT25M"},"status":{"privacyStatus":"public"}}]}""",
                )
                else -> error(url)
            }
        }

        assertEquals(listOf(Playlist("PL1", "Ride favourites", 12), Playlist("PL2", "Biathlon", 0)), gateway.ownPlaylists())
        val liked = gateway.likedVideos()
        assertEquals(listOf("v1"), liked.videos.map { it.id })
        assertEquals(1500, liked.videos.single().durationSeconds)
        assertEquals("L2", liked.nextPageToken)
        assertTrue(requested.any { "videos" in it && "myRating=like" in it })
    }

    @Test
    fun `search asks for videos only, inside a channel when given one`() = runTest(dispatcher) {
        val gateway = gateway {
            ok("""{"nextPageToken":"S2","items":[{"id":{"kind":"youtube#video","videoId":"v1"}},{"id":{"kind":"youtube#video","videoId":"v2"}}]}""")
        }

        assertEquals(SearchPage(listOf("v1", "v2"), "S2"), gateway.search("rook endgames", channelId = "UCchess"))
        val url = requested.single()
        assertTrue("search?" in url && "type=video" in url && "q=rook+endgames" in url && "channelId=UCchess" in url, url)
    }

    @Test
    fun `a channel's live stream is one live-event search of the channel, then its details, and none live is null`() = runTest(dispatcher) {
        val gateway = gateway { url ->
            when {
                "/search?" in url && "UCnews" in url -> ok("""{"items":[{"id":{"kind":"youtube#video","videoId":"live1"}}]}""")
                "/search?" in url -> ok("""{"items":[]}""")
                "/videos?" in url -> ok(
                    """{"items":[{"id":"live1","snippet":{"title":"News Live","channelId":"UCnews","channelTitle":"BBC News",
                          "publishedAt":"2026-12-05T09:00:00Z","liveBroadcastContent":"live"},"contentDetails":{"duration":"P0D"}}]}""",
                )
                else -> error(url)
            }
        }

        val stream = gateway.liveStream("UCnews")

        assertEquals("live1", stream?.id)
        assertEquals(Broadcast.Live, stream?.broadcast)
        val search = requested.single { "/search?" in it }
        assertTrue("type=video" in search && "eventType=live" in search && "channelId=UCnews" in search, search)
        assertEquals(null, gateway.liveStream("UCquiet"))
        assertEquals(1, requested.count { "UCquiet" in it }, "nothing live asks for no details")
    }

    @Test
    fun `a live stream search past the day's allowance is told apart too`() = runTest(dispatcher) {
        val gateway = gateway { YouTubeResponse(403, """{"error":{"code":403,"errors":[{"reason":"quotaExceeded"}]}}""") }

        assertFailsWith<SearchLimitReached> { gateway.liveStream("UCnews") }
    }

    @Test
    fun `search's used-up allowance is told apart from other refusals`() = runTest(dispatcher) {
        val quotaExceeded = YouTubeResponse(403, """{"error":{"code":403,"errors":[{"reason":"quotaExceeded"}]}}""")
        val gateway = gateway { quotaExceeded }

        assertFailsWith<SearchLimitReached> { gateway.search("rook") }
        val otherFailure = assertFailsWith<IOException> { gateway.ownPlaylists() }
        assertFalse(otherFailure is SearchLimitReached)
    }

    @Test
    fun `a ride playlist is created private, filled in order, and deleted`() = runTest(dispatcher) {
        val gateway = gateway { url ->
            when {
                "playlists?" in url && sent.last().method == "POST" -> ok("""{"id":"PLride","snippet":{"title":"Ride"}}""")
                "playlistItems?" in url -> ok("""{"id":"item"}""")
                else -> YouTubeResponse(204, "")
            }
        }

        val playlistId = gateway.createPrivatePlaylist("Ride · Dec 3, 6:40 pm")
        gateway.addToPlaylist(playlistId, "opening")
        gateway.addToPlaylist(playlistId, "endgame")
        gateway.deletePlaylist("PLold")

        assertEquals("PLride", playlistId)
        val (create, first, second, delete) = sent
        assertEquals("POST", create.method)
        assertTrue("playlists?part=snippet%2Cstatus" in create.url, create.url)
        val playlist = JSONObject(checkNotNull(create.body))
        assertEquals("Ride · Dec 3, 6:40 pm", playlist.getJSONObject("snippet").getString("title"))
        assertEquals("private", playlist.getJSONObject("status").getString("privacyStatus"))
        assertEquals(listOf("opening", "endgame"), listOf(first, second).map { it.videoIdInserted() })
        assertTrue(listOf(first, second).all { it.method == "POST" && "playlistItems?part=snippet" in it.url })
        assertEquals("DELETE", delete.method)
        assertTrue("playlists?id=PLold" in delete.url, delete.url)
    }

    @Test
    fun `deleting a playlist that is already gone is not a failure`() = runTest(dispatcher) {
        val notFound = """{"error":{"code":404,"errors":[{"reason":"playlistNotFound"}]}}"""

        gateway { YouTubeResponse(404, notFound) }.deletePlaylist("PLgone")
    }

    @Test
    fun `answers missing what a ride playlist needs are failures to reach YouTube, not crashes`() = runTest(dispatcher) {
        val gateway = gateway { url ->
            if ("videos?" in url) ok("""{"items":[{"id":"v1"}]}""") else ok("""{"snippet":{"title":"Ride"}}""")
        }

        assertFailsWith<IOException> { gateway.createPrivatePlaylist("Ride · Dec 3, 6:40 pm") }
        assertFailsWith<IOException> { gateway.videoDetails(listOf("v1")) }
        val bare = gateway { ok("""{"items":[{"id":"x"}]}""") }
        assertFailsWith<IOException> { bare.ownPlaylists() }
        assertFailsWith<IOException> { bare.playlistVideoIds("PLride") }
    }

    @Test
    fun `a refused write carries the API's status and reason, and a lost connection neither`() = runTest(dispatcher) {
        fun error(code: Int, reason: String) =
            YouTubeResponse(code, """{"error":{"code":$code,"errors":[{"reason":"$reason"}]}}""")
        val answers = listOf(
            error(409, "SERVICE_UNAVAILABLE"),
            error(404, "videoNotFound"),
            error(404, "playlistNotFound"),
            error(403, "quotaExceeded"),
            YouTubeResponse(500, "<html>Server Error</html>"),
        )

        val refusals = answers.map { answer ->
            assertFailsWith<YouTubeRefused> { gateway { answer }.addToPlaylist("PLride", "opening") }
        }

        assertEquals(
            listOf(409 to "SERVICE_UNAVAILABLE", 404 to "videoNotFound", 404 to "playlistNotFound", 403 to "quotaExceeded", 500 to null),
            refusals.map { it.status to it.reason },
        )
        val lost = assertFailsWith<IOException> { gateway { throw IOException("reset") }.addToPlaylist("PLride", "opening") }
        assertFalse(lost is YouTubeRefused)
    }

    @Test
    fun `a token the network kept from being fetched is a lost connection, not a missing sign-in`() = runTest(dispatcher) {
        val gateway = HttpYouTubeGateway(
            accessToken = { throw IOException("no network") },
            onTokenRefused = {},
            transport = { _, _ -> error("nothing to send without a token") },
            ioDispatcher = dispatcher,
        )

        assertFailsWith<IOException> { gateway.addToPlaylist("PLride", "opening") }

        assertEquals(
            listOf("POST playlistItems failed: no token (java.io.IOException: no network)"),
            ShadowLog.getLogsForTag("YouTube").map { it.msg },
        )
    }

    @Test
    fun `a playlist's videos are read across pages, the unpublished ones too, and a missing playlist is a failure`() =
        runTest(dispatcher) {
            val gateway = gateway { url ->
                if ("pageToken" !in url) {
                    ok("""{"nextPageToken":"P2","items":[{"contentDetails":{"videoId":"v1","videoPublishedAt":"2026-12-04T10:00:00Z"}}]}""")
                } else {
                    ok("""{"items":[{"contentDetails":{"videoId":"private"}}]}""")
                }
            }

            assertEquals(listOf("v1", "private"), gateway.playlistVideoIds("PLride"))
            val missing = gateway { YouTubeResponse(404, """{"error":{"errors":[{"reason":"playlistNotFound"}]}}""") }
            assertEquals(404, assertFailsWith<YouTubeRefused> { missing.playlistVideoIds("PLgone") }.status)
        }

    @Test
    fun `every failed call is logged with what was asked, the status and the reason, and never the token`() =
        runTest(dispatcher) {
            val conflict = YouTubeResponse(409, """{"error":{"errors":[{"reason":"SERVICE_UNAVAILABLE"}]}}""")

            assertFailsWith<IOException> { gateway(token = "s3cret") { conflict }.addToPlaylist("PLride", "opening") }
            assertFailsWith<IOException> {
                gateway(token = "s3cret") { throw IOException("reset") }.createPrivatePlaylist("Ride")
            }
            assertFailsWith<YouTubeSignInNeeded> { gateway(token = "s3cret") { YouTubeResponse(401, "") }.ownPlaylists() }

            val logged = ShadowLog.getLogsForTag("YouTube").map { it.msg }
            assertEquals(
                listOf(
                    "POST playlistItems failed: HTTP 409, reason SERVICE_UNAVAILABLE",
                    "POST playlists failed: no answer (java.io.IOException: reset)",
                    "GET playlists failed: HTTP 401, reason null",
                ),
                logged,
            )
            assertTrue(ShadowLog.getLogs().none { "s3cret" in it.msg || "Bearer" in it.msg })
        }

    private fun YouTubeRequest.videoIdInserted(): String {
        val snippet = JSONObject(checkNotNull(body)).getJSONObject("snippet")
        assertEquals("PLride", snippet.getString("playlistId"))
        return snippet.getJSONObject("resourceId").getString("videoId")
    }

    private fun ok(body: String) = YouTubeResponse(200, body)
}
