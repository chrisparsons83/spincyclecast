package com.spincyclecast.hub

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyChild
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.size
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.ColorImage
import com.spincyclecast.hub.settings.FallbackChannel
import com.spincyclecast.hub.storage.WatchProgress
import com.spincyclecast.hub.youtube.Broadcast
import com.spincyclecast.hub.youtube.FakeYouTubeGateway
import com.spincyclecast.hub.youtube.PlaylistPage
import com.spincyclecast.hub.youtube.YouTubeGateway
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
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

    @get:Rule
    val thumbnails = FakeThumbnails()

    private val now = Instant.parse("2026-12-05T18:00:00Z")
    private val gateway = FakeYouTubeGateway()
    private val chess = gateway.addChannel("chess", "Chess Club")
    private val puzzles = gateway.addChannel("puzzles", "Puzzle Rush", subscribed = false)

    private val watchProgress = MutableStateFlow<Map<String, WatchProgress>>(emptyMap())

    private fun daysAgo(days: Long): Instant = now - Duration.ofDays(days)

    private fun showBuilder(
        gateway: YouTubeGateway = this.gateway,
        fallbackChannel: FallbackChannel? = null,
        fontScale: Float = 1f,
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
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                MaterialTheme {
                    RideQueueBuilderScreen(
                        sources, queue, rideLengthSeconds = 45 * 60, actions = viewModel, onSignIn = {}, onDone = {},
                        fallbackNotice = notice,
                        watchProgress = progress,
                    )
                }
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

    private fun tapAdd() {
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasContentDescription("Add"))
        compose.onNodeWithContentDescription("Add").performClick()
    }

    /** A line that reads exactly [parts], such as a channel and its mark. */
    private fun reads(vararg parts: String) = SemanticsMatcher("reads ${parts.toList()}") { node ->
        node.config.getOrNull(SemanticsProperties.Text)?.map { it.text } == parts.toList()
    }

    /** That the source row titled [title] has the channel line [line]. */
    private fun assertRow(title: String, vararg line: String) {
        scrollTo(title)
        compose.onNode(hasText(title) and hasAnyChild(reads(*line))).assertExists()
    }

    /** How the first [text] on screen is laid out: a queued row's, as those come above the sources. */
    private fun firstLayout(text: String): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onAllNodesWithText(text, useUnmergedTree = true)[0]
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        return layouts.single()
    }

    /**
     * Taps the picture, left of the length in its corner, of the last row on
     * screen [length] long, or of the first when [queuedRow], as queued rows
     * come above the sources.
     */
    private fun tapThumbnail(length: String, queuedRow: Boolean = false) {
        val lengths = compose.onAllNodesWithText(length, useUnmergedTree = true)
        (if (queuedRow) lengths.onFirst() else lengths.onLast()).performTouchInput {
            click(Offset(-40.dp.toPx(), centerY))
        }
    }

    @Test
    fun `tapping a feed video's channel opens its page with its older uploads, and Back returns to the feed`() {
        gateway.upload(chess, "new", daysAgo(1), title = "Rook endgames")
        gateway.upload(chess, "old", daysAgo(400), title = "Lecture from last year")
        showBuilder()
        assertEquals(false, listed("Lecture from last year"))

        tap("Chess Club")
        assertEquals(true, listed("Lecture from last year"))

        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasContentDescription("Back"))
        compose.onNodeWithContentDescription("Back").performClick()
        assertEquals(false, listed("Lecture from last year"))
        assertEquals(true, listed("Rook endgames"))
    }

    @Test
    fun `when the uploads can't be read, the feed says so and the channels are still listed`() {
        gateway.uploadsFailing = true
        showBuilder()
        assertEquals(true, listed("Couldn't reach YouTube."))

        tap("Channels")

        assertEquals(true, listed("Couldn't reach YouTube."))
        assertEquals(true, listed("Chess Club"))
    }

    @Test
    fun `while the uploads are still loading, the channels are listed under the loading row`() {
        val uploadsPending = object : YouTubeGateway by gateway {
            override suspend fun playlistItems(playlistId: String, pageToken: String?): PlaylistPage = awaitCancellation()
        }
        showBuilder(uploadsPending)

        tap("Channels")

        assertEquals(true, listed("Refreshing your subscriptions"))
        assertEquals(true, listed("Chess Club"))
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
        tapAdd()
        tap("Playlists")
        tap("Ride favourites")
        tapAdd()
        tap("Search")
        compose.onNode(hasSetTextAction()).performTextInput("biathlon")
        compose.onNode(hasSetTextAction()).performImeAction()
        assertEquals(true, listed("Biathlon puzzle special"))
        assertEquals(false, listed("Biathlon puzzle in 40 seconds"))
        tapAdd()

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

        fun assertMarks() {
            assertRow("Rook endgames", "Chess Club", "· Watched")
            assertRow("Opening traps", "Chess Club", "· Partly watched, 10:00 left")
            assertRow("Ten minute tactics", "Chess Club")
        }
        assertMarks()

        scrollTo("Ten minute tactics")
        compose.onNode(reads("Chess Club")).performClick() // the only channel line with no mark
        assertMarks()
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

    @Test
    @Config(qualifiers = PHONE)
    fun `each video's thumbnail is asked for by its video ID, with the length, or Live, on it and not on the channel line`() {
        gateway.upload(chess, "endgames", daysAgo(1), durationSeconds = 20 * 60, title = "Rook endgames")
        gateway.upload(chess, "race", daysAgo(2), durationSeconds = 0, title = "Biathlon race", broadcast = Broadcast.Live)
        showBuilder()
        compose.waitForIdle()

        assertEquals(true, "https://i.ytimg.com/vi/endgames/mqdefault.jpg" in thumbnails.requested)
        assertEquals(true, "https://i.ytimg.com/vi/race/mqdefault.jpg" in thumbnails.requested)
        compose.onNode(hasText("Rook endgames") and hasText("20:00")).assertExists()
        compose.onNode(hasText("Biathlon race") and hasText("Live")).assertExists()
        assertEquals(false, shown("Chess Club ·"))
    }

    @Test
    fun `a channel's page, Liked, a playlist and search show each video's thumbnail too`() {
        gateway.upload(chess, "older", daysAgo(400), title = "Lecture from last year")
        gateway.like(gateway.upload(puzzles, "liked", daysAgo(50), title = "Puzzle marathon"))
        gateway.upload(puzzles, "listed", daysAgo(80), title = "Ride favourite")
        gateway.addPlaylist("Ride favourites", listOf("listed"))
        gateway.upload(puzzles, "found", daysAgo(90), title = "Biathlon special")
        showBuilder()

        fun assertThumbnail(videoId: String, title: String) {
            scrollTo(title)
            compose.waitForIdle()
            assertEquals(true, thumbnailUrl(videoId) in thumbnails.requested, videoId)
        }
        tap("Channels")
        tap("Chess Club")
        assertThumbnail("older", "Lecture from last year")
        tap("Liked")
        assertThumbnail("liked", "Puzzle marathon")
        tap("Playlists")
        tap("Ride favourites")
        assertThumbnail("listed", "Ride favourite")
        tap("Search")
        compose.onNode(hasSetTextAction()).performTextInput("biathlon")
        compose.onNode(hasSetTextAction()).performImeAction()
        assertThumbnail("found", "Biathlon special")
    }

    @Test
    @Config(qualifiers = PHONE)
    fun `a queued video whose picture fails keeps its row's height, with the length on it`() {
        gateway.upload(chess, "endgames", daysAgo(1), durationSeconds = 20 * 60, title = "Rook endgames")
        thumbnails.picture = { null }
        val viewModel = showBuilder()
        viewModel.add(viewModel.sources.value.feed.videos.single())
        compose.waitForIdle()

        val row = compose.onNode(hasText("≡") and hasText("Rook endgames") and hasText("20:00"))
        assertEquals(72.dp, row.getUnclippedBoundsInRoot().height)
    }

    @Test
    @Config(qualifiers = PHONE)
    fun `tapping a source row's thumbnail queues the video, tapping it again takes it out, and the button says which`() {
        gateway.upload(chess, "endgames", daysAgo(1), durationSeconds = 20 * 60, title = "Rook endgames")
        val viewModel = showBuilder()

        scrollTo("Rook endgames")
        tapThumbnail("20:00")
        assertEquals(listOf("endgames"), viewModel.queue.value.map { it.videoId })
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasContentDescription("Queued"))
        compose.onNodeWithContentDescription("Add").assertDoesNotExist()

        tapThumbnail("20:00")
        assertEquals(emptyList(), viewModel.queue.value.map { it.videoId })
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasContentDescription("Add"))
        compose.onNodeWithContentDescription("Queued").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = PHONE)
    fun `a picture that fails leaves its row the same size with the length on it, and is asked for again when the row next appears`() {
        gateway.upload(chess, "endgames", daysAgo(1), durationSeconds = 20 * 60, title = "Rook endgames")
        thumbnails.picture = { null }
        showBuilder()

        fun rowBounds(): List<DpRect> {
            scrollTo("Rook endgames")
            val title = compose.onNodeWithText("Rook endgames", useUnmergedTree = true).getUnclippedBoundsInRoot()
            val row = compose.onNode(hasText("Rook endgames") and hasText("20:00")).getUnclippedBoundsInRoot()
            return listOf(title, row)
        }
        val failed = rowBounds()
        thumbnails.requested.clear()

        thumbnails.picture = { ColorImage(width = 320, height = 180) }
        tap("Channels")
        tap("Feed")
        val arrived = rowBounds()

        assertEquals(true, thumbnailUrl("endgames") in thumbnails.requested)
        assertEquals(failed.map { it.size }, arrived.map { it.size })
        assertEquals(failed.map { it.left }, arrived.map { it.left })
    }

    @Test
    @Config(qualifiers = PHONE)
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `queued rows are one height however long the title, and dragging past half a row moves a video one place`() {
        val long = "Every rook endgame you will ever need to know, explained slowly from the very first move to the last"
        gateway.upload(chess, "short", daysAgo(1), durationSeconds = 20 * 60, title = "Opening traps")
        gateway.upload(chess, "long", daysAgo(2), durationSeconds = 30 * 60, title = long)
        val viewModel = showBuilder()
        viewModel.sources.value.feed.videos.forEach(viewModel::add)
        compose.waitForIdle()

        fun queuedRow(title: String) = compose.onNode(hasText(title) and hasText("≡")).getUnclippedBoundsInRoot()
        assertEquals(listOf(72.dp, 72.dp), listOf("Opening traps", long).map { queuedRow(it).height })
        val title = firstLayout(long)
        assertEquals(2, title.lineCount)
        assertEquals(true, title.isLineEllipsized(1))

        fun dragFirstDown(distance: Dp) {
            compose.onAllNodesWithText("≡", useUnmergedTree = true)[0].performTouchInput {
                down(center)
                moveBy(Offset(0f, viewConfiguration.touchSlop))
                moveBy(Offset(0f, distance.toPx()))
                up()
            }
            compose.waitForIdle()
        }
        dragFirstDown(30.dp)
        assertEquals(listOf("short", "long"), viewModel.queue.value.map { it.videoId })
        dragFirstDown(40.dp)
        assertEquals(listOf("long", "short"), viewModel.queue.value.map { it.videoId })
    }

    @Test
    @Config(qualifiers = PHONE)
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `at the largest font size queued rows are still one height, with room for a long title and the watch mark`() {
        val long = "Every rook endgame you will ever need to know, explained slowly from the very first move to the last"
        gateway.upload(chess, "short", daysAgo(1), durationSeconds = 20 * 60, title = "Opening traps")
        gateway.upload(chess, "seen", daysAgo(2), durationSeconds = 20 * 60, title = long)
        watchProgress.value = progress(seen = 18 * 60 to 20 * 60, started = 20 * 60 to 30 * 60)
        val viewModel = showBuilder(fontScale = 2f)
        viewModel.sources.value.feed.videos.reversed().forEach(viewModel::add)
        compose.waitForIdle()

        val heights = listOf("Opening traps", long).map { title ->
            compose.onNode(hasText(title) and hasText("≡")).getUnclippedBoundsInRoot().height
        }
        assertEquals(1, heights.distinct().size)
        assertEquals(2, firstLayout(long).lineCount)
        assertEquals(false, firstLayout("· Watched").didOverflowHeight)
    }

    @Test
    @Config(qualifiers = PHONE)
    fun `tapping a queued video's thumbnail does nothing`() {
        gateway.upload(chess, "endgames", daysAgo(1), durationSeconds = 20 * 60, title = "Rook endgames")
        val viewModel = showBuilder()
        viewModel.add(viewModel.sources.value.feed.videos.single())
        compose.waitForIdle()

        compose.onNode(hasText("≡") and hasText("Rook endgames")).assertHasNoClickAction()
        tapThumbnail("20:00", queuedRow = true)
        assertEquals(listOf("endgames"), viewModel.queue.value.map { it.videoId })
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
        tapAdd()

        assertEquals(listOf("short-one", "news-live"), viewModel.queue.value.map { it.videoId })
        scrollTo("BBC News Live")
        compose.onNode(hasText("BBC News Live") and hasText("Live") and hasText("BBC News") and hasText("· Fallback Channel")).assertExists()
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
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasContentDescription("Add"))
        compose.onAllNodesWithContentDescription("Add")[0].performClick() // the newest: the live race
        assertEquals(false, shown("won't play unless the stream ends"))
        tapAdd() // the only one left, now queued after it
        assertEquals(true, shown("won't play unless the stream ends: Ten minute tactics"))
    }
}

/** A phone-sized screen, so the lazy list lays out the source rows below the meter and the queue. */
private const val PHONE = "w411dp-h891dp"
