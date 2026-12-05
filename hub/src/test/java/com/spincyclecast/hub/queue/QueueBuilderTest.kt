package com.spincyclecast.hub.queue

import com.spincyclecast.hub.youtube.Broadcast
import com.spincyclecast.hub.youtube.FakeYouTubeGateway
import com.spincyclecast.hub.youtube.Privacy
import com.spincyclecast.hub.youtube.RegionRestriction
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class QueueBuilderTest {

    private val now = Instant.parse("2026-12-05T18:00:00Z")
    private val clock = Clock.fixed(now, ZoneOffset.UTC)
    private val gateway = FakeYouTubeGateway()

    private fun daysAgo(days: Long, hours: Long = 0): Instant = now - Duration.ofDays(days) - Duration.ofHours(hours)

    private fun TestScope.builder() = QueueBuilder(gateway, clock, region = "US", scope = backgroundScope)

    @Test
    fun `the feed merges the last 14 days of uploads from every subscription, newest first`() = runTest {
        val chess = gateway.addChannel("chess", "Chess Club")
        val biathlon = gateway.addChannel("biathlon", "Biathlon World")
        gateway.upload(chess, "chess-old", daysAgo(15))
        gateway.upload(chess, "chess-new", daysAgo(1))
        gateway.upload(biathlon, "biathlon-mid", daysAgo(3))
        gateway.upload(biathlon, "biathlon-edge", daysAgo(13, hours = 23))
        val builder = builder()

        builder.refreshFeed()
        runCurrent()

        assertEquals(LoadStatus.Loaded, builder.feed.value.status)
        assertEquals(
            listOf("chess-new", "biathlon-mid", "biathlon-edge"),
            builder.feed.value.videos.map { it.videoId },
        )
        val first = builder.feed.value.videos.first()
        assertEquals("Chess Club", first.channelTitle)
        assertEquals(30 * 60, first.durationSeconds)
    }

    @Test
    fun `a busy channel's recent uploads are all fetched across pages, and older pages are never read`() = runTest {
        val small = FakeYouTubeGateway(pageSize = 2)
        val podcast = small.addChannel("podcast")
        for (day in 1L..5L) small.upload(podcast, "recent-$day", daysAgo(day))
        for (day in 20L..30L) small.upload(podcast, "old-$day", daysAgo(day))
        val builder = QueueBuilder(small, clock, region = "US", scope = backgroundScope)

        builder.refreshFeed()
        runCurrent()

        assertEquals((1..5).map { "recent-$it" }, builder.feed.value.videos.map { it.videoId })
        assertEquals(3, small.playlistPagesRead)
    }

    @Test
    fun `upcoming streams, Shorts, private, deleted and region-blocked videos are hidden, but live streams are not`() = runTest {
        val chess = gateway.addChannel("chess")
        gateway.upload(chess, "ordinary", daysAgo(1))
        gateway.upload(chess, "upcoming", daysAgo(1), durationSeconds = 0, broadcast = Broadcast.Upcoming)
        gateway.upload(chess, "live", daysAgo(1), durationSeconds = 0, broadcast = Broadcast.Live)
        gateway.upload(chess, "short", daysAgo(1), durationSeconds = 60)
        gateway.upload(chess, "just-over-a-minute", daysAgo(1), durationSeconds = 61)
        gateway.upload(chess, "private", daysAgo(1), privacy = Privacy.Private)
        gateway.upload(chess, "unlisted", daysAgo(1), privacy = Privacy.Unlisted)
        gateway.upload(chess, "deleted", daysAgo(1))
        gateway.delete("deleted")
        gateway.upload(chess, "blocked-here", daysAgo(1), regions = RegionRestriction(blocked = setOf("US")))
        gateway.upload(chess, "blocked-elsewhere", daysAgo(1), regions = RegionRestriction(blocked = setOf("DE")))
        gateway.upload(chess, "only-elsewhere", daysAgo(1), regions = RegionRestriction(allowed = setOf("DE")))
        gateway.upload(chess, "allowed-here", daysAgo(1), regions = RegionRestriction(allowed = setOf("CA", "US")))
        val builder = builder()

        builder.refreshFeed()
        runCurrent()

        assertEquals(
            setOf("ordinary", "live", "just-over-a-minute", "unlisted", "blocked-elsewhere", "allowed-here"),
            builder.feed.value.videos.map { it.videoId }.toSet(),
        )
    }

    @Test
    fun `with the rider's country unknown, only videos blocked everywhere are hidden`() = runTest {
        val chess = gateway.addChannel("chess")
        gateway.upload(chess, "blocked-somewhere", daysAgo(1), regions = RegionRestriction(blocked = setOf("US")))
        gateway.upload(chess, "allowed-somewhere", daysAgo(1), regions = RegionRestriction(allowed = setOf("DE")))
        gateway.upload(chess, "allowed-nowhere", daysAgo(1), regions = RegionRestriction(allowed = emptySet()))
        val builder = QueueBuilder(gateway, clock, region = null, scope = backgroundScope)

        builder.refreshFeed()
        runCurrent()

        assertEquals(setOf("blocked-somewhere", "allowed-somewhere"), builder.feed.value.videos.map { it.videoId }.toSet())
    }

    @Test
    fun `a rider who isn't signed in is asked to sign in, and the feed loads once they have`() = runTest {
        val chess = gateway.addChannel("chess")
        gateway.upload(chess, "chess-new", daysAgo(1))
        gateway.signedIn = false
        val builder = builder()

        builder.refreshFeed()
        runCurrent()
        assertEquals(Feed(emptyList(), LoadStatus.NeedsSignIn), builder.feed.value)

        gateway.signedIn = true
        builder.refreshFeed()
        runCurrent()
        assertEquals(listOf("chess-new"), builder.feed.value.videos.map { it.videoId })
    }

    @Test
    fun `a failed refresh keeps the last feed showing`() = runTest {
        val chess = gateway.addChannel("chess")
        gateway.upload(chess, "chess-new", daysAgo(1))
        val builder = builder()
        builder.refreshFeed()
        runCurrent()

        gateway.offline = true
        gateway.upload(chess, "chess-newer", daysAgo(0, hours = 1))
        builder.refreshFeed()
        runCurrent()

        assertEquals(LoadStatus.Failed, builder.feed.value.status)
        assertEquals(listOf("chess-new"), builder.feed.value.videos.map { it.videoId })
    }

    @Test
    fun `the feed filters by channel and by length under 20, 20 to 60 and over 60 minutes`() = runTest {
        val chess = gateway.addChannel("chess", "Chess Club")
        val biathlon = gateway.addChannel("biathlon", "Biathlon World")
        gateway.upload(chess, "chess-19", daysAgo(1), durationSeconds = 19 * 60 + 59)
        gateway.upload(chess, "chess-20", daysAgo(2), durationSeconds = 20 * 60)
        gateway.upload(biathlon, "biathlon-60", daysAgo(3), durationSeconds = 60 * 60)
        gateway.upload(biathlon, "biathlon-61", daysAgo(4), durationSeconds = 60 * 60 + 1)
        val builder = builder()
        builder.refreshFeed()
        runCurrent()
        val feed = builder.feed.value

        assertEquals(listOf("Biathlon World", "Chess Club"), feed.channels.map { it.title })
        fun shown(filter: FeedFilter) = feed.videos.filter(filter::matches).map { it.videoId }
        assertEquals(listOf("chess-19", "chess-20", "biathlon-60", "biathlon-61"), shown(FeedFilter()))
        assertEquals(listOf("chess-19", "chess-20"), shown(FeedFilter(channelId = "chess")))
        assertEquals(listOf("chess-19"), shown(FeedFilter(length = LengthFilter.Under20)))
        assertEquals(listOf("chess-20", "biathlon-60"), shown(FeedFilter(length = LengthFilter.From20To60)))
        assertEquals(listOf("biathlon-61"), shown(FeedFilter(length = LengthFilter.Over60)))
        assertEquals(emptyList(), shown(FeedFilter(channelId = "chess", length = LengthFilter.Over60)))
    }

    @Test
    fun `the channel list holds every subscription by title, even one with nothing in the feed`() = runTest {
        val chess = gateway.addChannel("chess", "chess Club")
        gateway.addChannel("biathlon", "Biathlon World")
        gateway.addChannel("puzzles", "Puzzle Rush", subscribed = false)
        gateway.upload(chess, "chess-new", daysAgo(1))
        val builder = builder()

        builder.refreshFeed()
        runCurrent()

        assertEquals(listOf("Biathlon World", "chess Club"), builder.feed.value.subscriptions.map { it.title })
        assertEquals(listOf("chess Club"), builder.feed.value.channels.map { it.title })
    }

    @Test
    fun `a channel page lists the whole upload history newest first, a page at a time as the rider scrolls`() = runTest {
        val small = FakeYouTubeGateway(pageSize = 2)
        val chess = small.addChannel("chess", "Chess Club")
        for (n in 1L..5L) small.upload(chess, "video-$n", daysAgo(n * 100))
        small.upload(chess, "short", daysAgo(150), durationSeconds = 45)
        val builder = QueueBuilder(small, clock, region = "US", scope = backgroundScope)
        fun shown(listing: VideoListing) = listing.state.value.videos.map { it.videoId }

        val page = builder.channelUploads("chess")
        runCurrent()
        assertEquals(listOf("video-1"), shown(page))
        assertTrue(page.state.value.hasMore)

        page.loadMore()
        runCurrent()
        assertEquals(listOf("video-1", "video-2", "video-3"), shown(page))

        page.loadMore()
        runCurrent()
        assertEquals((1..5).map { "video-$it" }, shown(page))
        assertEquals(LoadStatus.Loaded, page.state.value.status)
        assertFalse(page.state.value.hasMore)

        page.loadMore()
        runCurrent()
        assertEquals(5, page.state.value.videos.size)
    }

    @Test
    fun `a failed page keeps what was loaded, and scrolling again retries it`() = runTest {
        val small = FakeYouTubeGateway(pageSize = 1)
        val chess = small.addChannel("chess")
        small.upload(chess, "newer", daysAgo(1))
        small.upload(chess, "older", daysAgo(2))
        val builder = QueueBuilder(small, clock, region = "US", scope = backgroundScope)
        val page = builder.channelUploads("chess")
        runCurrent()

        small.offline = true
        page.loadMore()
        runCurrent()
        assertEquals(LoadStatus.Failed, page.state.value.status)
        assertEquals(listOf("newer"), page.state.value.videos.map { it.videoId })

        small.offline = false
        page.loadMore()
        runCurrent()
        assertEquals(listOf("newer", "older"), page.state.value.videos.map { it.videoId })
    }

    @Test
    fun `search inside a channel finds only its videos however old, and search finds any channel's`() = runTest {
        val chess = gateway.addChannel("chess", "Chess Club")
        val puzzles = gateway.addChannel("puzzles", "Puzzle Rush", subscribed = false)
        gateway.upload(chess, "old-endgame", daysAgo(900), title = "Rook endgames, 1998 lecture")
        gateway.upload(chess, "opening", daysAgo(2), title = "Opening traps")
        gateway.upload(puzzles, "puzzle-endgame", daysAgo(5), title = "Endgame puzzles")
        gateway.upload(puzzles, "endgame-short", daysAgo(1), durationSeconds = 30, title = "Endgame in 30 seconds")
        val builder = builder()

        val inChannel = builder.channelSearch("chess", "endgame")
        val everywhere = builder.search("endgame")
        runCurrent()

        assertEquals(listOf("old-endgame"), inChannel.state.value.videos.map { it.videoId })
        assertEquals(setOf("old-endgame", "puzzle-endgame"), everywhere.state.value.videos.map { it.videoId }.toSet())
    }

    @Test
    fun `once the day's searches are used up, search says so while other sources still load`() = runTest {
        val chess = gateway.addChannel("chess")
        gateway.upload(chess, "endgames", daysAgo(1), title = "Rook endgames")
        gateway.searchesLeftToday = 1
        val builder = builder()

        val first = builder.search("rook")
        runCurrent()
        val second = builder.channelSearch("chess", "rook")
        builder.refreshFeed()
        runCurrent()

        assertEquals(listOf("endgames"), first.state.value.videos.map { it.videoId })
        assertEquals(LoadStatus.SearchLimitReached, second.state.value.status)
        assertEquals(listOf("endgames"), builder.feed.value.videos.map { it.videoId })
    }

    @Test
    fun `the rider's own playlists are listed by title, and each lists its videos in the playlist's order`() = runTest {
        val chess = gateway.addChannel("chess")
        gateway.upload(chess, "older", daysAgo(30))
        gateway.upload(chess, "newer", daysAgo(1))
        gateway.upload(chess, "short", daysAgo(2), durationSeconds = 50)
        gateway.addPlaylist("Ride favourites", listOf("older", "short", "newer"))
        gateway.addPlaylist("biathlon races", emptyList())
        val builder = builder()

        builder.refreshOwnPlaylists()
        runCurrent()
        val playlists = builder.ownPlaylists.value
        assertEquals(LoadStatus.Loaded, playlists.status)
        assertEquals(listOf("biathlon races", "Ride favourites"), playlists.playlists.map { it.title })

        val favourites = builder.playlist(playlists.playlists.last().id)
        runCurrent()
        assertEquals(listOf("older", "newer"), favourites.state.value.videos.map { it.videoId })
    }

    @Test
    fun `Liked lists the rider's liked videos, latest like first, and a channel page opens from any of them`() = runTest {
        val chess = gateway.addChannel("chess", "Chess Club")
        val puzzles = gateway.addChannel("puzzles", "Puzzle Rush", subscribed = false)
        gateway.like(gateway.upload(chess, "endgames", daysAgo(400)))
        gateway.like(gateway.upload(puzzles, "puzzles", daysAgo(3)))
        gateway.like(gateway.upload(puzzles, "upcoming", daysAgo(0), durationSeconds = 0, broadcast = Broadcast.Upcoming))
        gateway.upload(puzzles, "not-liked", daysAgo(10))
        val builder = builder()

        val liked = builder.liked()
        runCurrent()
        assertEquals(listOf("puzzles", "endgames"), liked.state.value.videos.map { it.videoId })

        val channelPage = builder.channelUploads(liked.state.value.videos.first().channelId)
        runCurrent()
        assertEquals(listOf("puzzles", "not-liked"), channelPage.state.value.videos.map { it.videoId })
    }

    @Test
    fun `queued videos fill the coverage meter by their full length, one segment each, in queue order`() = runTest {
        val chess = gateway.addChannel("chess", "Chess Club")
        gateway.upload(chess, "opening", daysAgo(1), durationSeconds = 25 * 60, title = "Opening traps")
        gateway.upload(chess, "endgame", daysAgo(2), durationSeconds = 12 * 60 + 30, title = "Rook endgames")
        val builder = builder()
        builder.refreshFeed()
        runCurrent()
        val (opening, endgame) = builder.feed.value.videos

        assertEquals(emptyList(), builder.queue.value)
        builder.add(endgame)
        builder.add(opening)
        builder.add(endgame)

        assertEquals(
            listOf(
                QueuedVideo("endgame", "Rook endgames", "Chess Club", 750, live = false, fallbackChannel = false),
                QueuedVideo("opening", "Opening traps", "Chess Club", 1500, live = false, fallbackChannel = false),
            ),
            builder.queue.value,
        )
        val meter = CoverageMeter(builder.queue.value, rideLengthSeconds = 45 * 60)
        assertEquals(listOf(750, 1500), meter.segmentSeconds)
        assertEquals(2250, meter.queuedSeconds)
        assertEquals(450, meter.shortBySeconds)
        assertEquals(0, CoverageMeter(builder.queue.value, rideLengthSeconds = 35 * 60).shortBySeconds)
        assertEquals(0, CoverageMeter(builder.queue.value, rideLengthSeconds = null).shortBySeconds)
    }

    @Test
    fun `the rider reorders and removes queued videos, and taking the queue for a ride leaves the next one empty`() = runTest {
        val chess = gateway.addChannel("chess")
        for (id in listOf("a", "b", "c", "d")) gateway.upload(chess, id, daysAgo(1))
        val builder = builder()
        builder.refreshFeed()
        runCurrent()
        builder.feed.value.videos.forEach(builder::add)
        fun queued() = builder.queue.value.map { it.videoId }

        builder.move(from = 0, to = 2)
        assertEquals(listOf("b", "c", "a", "d"), queued())
        builder.move(from = 3, to = 0)
        assertEquals(listOf("d", "b", "c", "a"), queued())
        builder.remove("c")
        assertEquals(listOf("d", "b", "a"), queued())

        builder.clear()
        assertEquals(emptyList(), builder.queue.value)
    }
}
