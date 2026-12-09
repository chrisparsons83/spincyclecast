package com.spincyclecast.hub

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.spincyclecast.hub.settings.FallbackChannel
import com.spincyclecast.hub.storage.WatchProgress
import com.spincyclecast.hub.youtube.Broadcast
import com.spincyclecast.hub.youtube.FakeYouTubeGateway
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals

/** The builder screen as the rider uses it, with the real view model in front of a fake YouTube. */
@RunWith(RobolectricTestRunner::class)
class RideQueueBuilderScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private val now = Instant.parse("2026-12-05T18:00:00Z")
    private val gateway = FakeYouTubeGateway()
    private val chess = gateway.addChannel("chess", "Chess Club")
    private val puzzles = gateway.addChannel("puzzles", "Puzzle Rush", subscribed = false)

    private val watchProgress = MutableStateFlow<Map<String, WatchProgress>>(emptyMap())

    private fun daysAgo(days: Long): Instant = now - Duration.ofDays(days)

    private fun showBuilder(
        gateway: FakeYouTubeGateway = this.gateway,
        fallbackChannel: FallbackChannel? = null,
    ): RideQueueViewModel {
        val viewModel = RideQueueViewModel(
            gateway, Clock.fixed(now, ZoneOffset.UTC), region = "US", fallbackChannel = { fallbackChannel }, watchProgress = watchProgress,
        )
        viewModel.refreshFeed()
        viewModel.refreshFallback()
        compose.setContent {
            val sources by viewModel.sources.collectAsStateWithLifecycle()
            val queue by viewModel.queue.collectAsStateWithLifecycle()
            val notice by viewModel.fallbackNotice.collectAsStateWithLifecycle()
            val progress by viewModel.watchProgress.collectAsStateWithLifecycle()
            MaterialTheme {
                RideQueueBuilderScreen(
                    sources, queue, rideLengthSeconds = 45 * 60, actions = viewModel, onSignIn = {}, onDone = {},
                    fallbackNotice = notice,
                    watchProgress = progress,
                )
            }
        }
        return viewModel
    }

    private fun scrollTo(text: String) {
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(text, substring = true))
    }

    private fun tap(text: String) {
        scrollTo(text)
        compose.onNodeWithText(text, substring = true).performClick()
    }

    /** Whether [text] is on screen now, outside the scrolling list too. */
    private fun shown(text: String): Boolean =
        compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()

    /** Whether the builder lists [text] anywhere, scrolling to find it. */
    private fun listed(text: String): Boolean = runCatching { scrollTo(text) }.isSuccess

    @Test
    fun `tapping a feed video's channel opens its page with its older uploads, and Back returns to the feed`() {
        gateway.upload(chess, "new", daysAgo(1), title = "Rook endgames")
        gateway.upload(chess, "old", daysAgo(400), title = "Lecture from last year")
        showBuilder()
        assertEquals(false, listed("Lecture from last year"))

        tap("Chess Club ·")
        assertEquals(true, listed("Lecture from last year"))

        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasContentDescription("Back"))
        compose.onNodeWithContentDescription("Back").performClick()
        assertEquals(false, listed("Lecture from last year"))
        assertEquals(true, listed("Rook endgames"))
    }

    @Test
    fun `a channel page searches the channel and filters by length`() {
        gateway.upload(chess, "endgames", daysAgo(500), durationSeconds = 70 * 60, title = "Endgames masterclass")
        gateway.upload(chess, "openings", daysAgo(600), durationSeconds = 10 * 60, title = "Openings in ten minutes")
        gateway.upload(chess, "endgame-quick", daysAgo(700), durationSeconds = 15 * 60, title = "Quick endgame tips")
        showBuilder()

        tap("Channels")
        tap("Chess Club")
        assertEquals(true, listed("Openings in ten minutes"))
        tap("> 60 min")
        assertEquals(listOf(true, false, false), listOf("Endgames masterclass", "Openings in ten minutes", "Quick endgame tips").map(::listed))

        tap("> 60 min")
        compose.onNode(hasSetTextAction()).performTextInput("endgame")
        compose.onNode(hasSetTextAction()).performImeAction()
        assertEquals(listOf(true, false, true), listOf("Endgames masterclass", "Openings in ten minutes", "Quick endgame tips").map(::listed))
    }

    @Test
    fun `videos from Liked, a playlist and search all go in the queue, and a Short never shows`() {
        val liked = gateway.upload(puzzles, "liked", daysAgo(50), title = "Puzzle marathon")
        gateway.like(liked)
        gateway.upload(chess, "listed", daysAgo(80), title = "Ride favourite")
        gateway.addPlaylist("Ride favourites", listOf("listed"))
        gateway.upload(puzzles, "found", daysAgo(90), title = "Biathlon puzzle special")
        gateway.upload(puzzles, "short", daysAgo(2), durationSeconds = 40, title = "Biathlon puzzle in 40 seconds")
        val viewModel = showBuilder()

        tap("Liked")
        tap("Add")
        tap("Playlists")
        tap("Ride favourites")
        tap("Add")
        tap("Search")
        compose.onNode(hasSetTextAction()).performTextInput("biathlon")
        compose.onNode(hasSetTextAction()).performImeAction()
        assertEquals(true, listed("Biathlon puzzle special"))
        assertEquals(false, listed("Biathlon puzzle in 40 seconds"))
        tap("Add")

        assertEquals(listOf("liked", "listed", "found"), viewModel.queue.value.map { it.videoId })
    }

    @Test
    fun `further search results load only when the rider asks, as each page is another search`() {
        val small = FakeYouTubeGateway(pageSize = 2)
        val club = small.addChannel("chess", "Chess Club")
        for (n in 1L..3L) small.upload(club, "study-$n", daysAgo(n * 10), title = "Endgame study $n")
        showBuilder(small)

        tap("Search")
        compose.onNode(hasSetTextAction()).performTextInput("endgame")
        compose.onNode(hasSetTextAction()).performImeAction()
        assertEquals(true, listed("Endgame study 2"))
        assertEquals(false, listed("Endgame study 3"))
        assertEquals(99, small.searchesLeftToday)

        tap("More results")
        assertEquals(true, listed("Endgame study 3"))
        assertEquals(98, small.searchesLeftToday)
    }

    @Test
    fun `watched and partly watched videos are marked in the feed and on the channel page`() {
        gateway.upload(chess, "seen", daysAgo(1), durationSeconds = 20 * 60, title = "Rook endgames")
        gateway.upload(chess, "started", daysAgo(2), durationSeconds = 30 * 60, title = "Opening traps")
        gateway.upload(chess, "fresh", daysAgo(3), durationSeconds = 10 * 60, title = "Ten minute tactics")
        watchProgress.value = progress(seen = 18 * 60 to 20 * 60, started = 20 * 60 to 30 * 60)
        showBuilder()

        assertEquals(true, listed("Chess Club · 20:00 · Watched"))
        assertEquals(true, listed("Chess Club · 30:00 · Partly watched, 10:00 left"))
        assertEquals(true, listed("Chess Club · 10:00"))
        assertEquals(false, listed("Chess Club · 10:00 ·"))

        tap("Chess Club · 10:00")
        assertEquals(true, listed("Chess Club · 20:00 · Watched"))
        assertEquals(true, listed("Chess Club · 30:00 · Partly watched, 10:00 left"))
    }

    @Test
    fun `the meter counts only the time left of a partly watched video, and a watched one in full`() {
        gateway.upload(chess, "seen", daysAgo(1), durationSeconds = 20 * 60, title = "Rook endgames")
        gateway.upload(chess, "started", daysAgo(2), durationSeconds = 30 * 60, title = "Opening traps")
        watchProgress.value = progress(seen = 19 * 60 to 20 * 60, started = 20 * 60 to 30 * 60)
        val viewModel = showBuilder()

        viewModel.add(viewModel.sources.value.feed.videos.first { it.videoId == "started" })
        viewModel.add(viewModel.sources.value.feed.videos.first { it.videoId == "seen" })

        assertEquals(true, shown("30:00 queued of a 45:00 ride"))
        assertEquals(true, shown("15:00 shorter than the ride"))
    }

    /** Watch Progress for the videos "seen" and "started", each as furthest to duration, in seconds. */
    private fun progress(seen: Pair<Int, Int>, started: Pair<Int, Int>) = mapOf(
        "seen" to WatchProgress("seen", seen.first, seen.second, now),
        "started" to WatchProgress("started", started.first, started.second, now),
    )

    @Test
    fun `the Fallback Channel's live stream ends the queue, hatched and removable, and nothing is short while it is there`() {
        val news = gateway.addChannel("news", "BBC News", subscribed = false)
        gateway.upload(news, "news-live", daysAgo(0), durationSeconds = 0, title = "BBC News Live", broadcast = Broadcast.Live)
        gateway.upload(chess, "short-one", daysAgo(1), durationSeconds = 10 * 60, title = "Ten minute tactics")
        val viewModel = showBuilder(fallbackChannel = FallbackChannel("news", "BBC News"))
        tap("Add")

        assertEquals(listOf("short-one", "news-live"), viewModel.queue.value.map { it.videoId })
        assertEquals(true, listed("BBC News · Live · Fallback Channel"))
        assertEquals(false, shown("shorter than the ride"))

        viewModel.remove("news-live") // what swiping its row away does
        compose.waitForIdle()
        assertEquals(listOf("short-one"), viewModel.queue.value.map { it.videoId })
        assertEquals(true, shown("shorter than the ride"))
    }

    @Test
    fun `a Fallback Channel that isn't live says so, and a video queued after a live stream is warned about`() {
        gateway.addChannel("news", "BBC News", subscribed = false)
        gateway.upload(chess, "race", daysAgo(1), durationSeconds = 0, title = "Live biathlon race", broadcast = Broadcast.Live)
        gateway.upload(chess, "after", daysAgo(2), durationSeconds = 10 * 60, title = "Ten minute tactics")
        showBuilder(fallbackChannel = FallbackChannel("news", "BBC News"))

        assertEquals(true, shown("BBC News isn't live right now"))
        scrollTo("Add")
        compose.onAllNodesWithText("Add")[0].performClick() // the newest: the live race
        assertEquals(false, shown("won't play unless the stream ends"))
        tap("Add") // the only one left, now queued after it
        assertEquals(true, shown("won't play unless the stream ends: Ten minute tactics"))
    }
}
