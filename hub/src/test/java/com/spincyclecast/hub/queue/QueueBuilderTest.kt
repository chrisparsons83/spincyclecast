package com.spincyclecast.hub.queue

import com.spincyclecast.hub.youtube.FakeYouTubeGateway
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

@OptIn(ExperimentalCoroutinesApi::class)
class QueueBuilderTest {

    private val now = Instant.parse("2026-12-05T18:00:00Z")
    private val clock = Clock.fixed(now, ZoneOffset.UTC)
    private val gateway = FakeYouTubeGateway()

    private fun daysAgo(days: Long, hours: Long = 0): Instant = now - Duration.ofDays(days) - Duration.ofHours(hours)

    private fun TestScope.builder() = QueueBuilder(gateway, clock, backgroundScope)

    @Test
    fun `the feed merges the last 14 days of uploads from every subscription, newest first`() = runTest {
        val chess = gateway.channel("chess", "Chess Club")
        val biathlon = gateway.channel("biathlon", "Biathlon World")
        gateway.upload(chess, "chess-old", daysAgo(15))
        gateway.upload(chess, "chess-new", daysAgo(1))
        gateway.upload(biathlon, "biathlon-mid", daysAgo(3))
        gateway.upload(biathlon, "biathlon-edge", daysAgo(13, hours = 23))
        val builder = builder()

        builder.refreshFeed()
        runCurrent()

        assertEquals(FeedStatus.Fresh, builder.feed.value.status)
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
        val podcast = small.channel("podcast")
        for (day in 1L..5L) small.upload(podcast, "recent-$day", daysAgo(day))
        for (day in 20L..30L) small.upload(podcast, "old-$day", daysAgo(day))
        val builder = QueueBuilder(small, clock, backgroundScope)

        builder.refreshFeed()
        runCurrent()

        assertEquals((1..5).map { "recent-$it" }, builder.feed.value.videos.map { it.videoId })
        assertEquals(3, small.playlistPagesRead)
    }

    @Test
    fun `a rider who isn't signed in is asked to sign in, and the feed loads once they have`() = runTest {
        val chess = gateway.channel("chess")
        gateway.upload(chess, "chess-new", daysAgo(1))
        gateway.signedIn = false
        val builder = builder()

        builder.refreshFeed()
        runCurrent()
        assertEquals(Feed(emptyList(), FeedStatus.NeedsSignIn), builder.feed.value)

        gateway.signedIn = true
        builder.refreshFeed()
        runCurrent()
        assertEquals(listOf("chess-new"), builder.feed.value.videos.map { it.videoId })
    }

    @Test
    fun `a failed refresh keeps the last feed showing`() = runTest {
        val chess = gateway.channel("chess")
        gateway.upload(chess, "chess-new", daysAgo(1))
        val builder = builder()
        builder.refreshFeed()
        runCurrent()

        gateway.offline = true
        gateway.upload(chess, "chess-newer", daysAgo(0, hours = 1))
        builder.refreshFeed()
        runCurrent()

        assertEquals(FeedStatus.Failed, builder.feed.value.status)
        assertEquals(listOf("chess-new"), builder.feed.value.videos.map { it.videoId })
    }

    @Test
    fun `the feed filters by channel and by length under 20, 20 to 60 and over 60 minutes`() = runTest {
        val chess = gateway.channel("chess", "Chess Club")
        val biathlon = gateway.channel("biathlon", "Biathlon World")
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
    fun `queued videos fill the coverage meter by their full length, one segment each, in queue order`() = runTest {
        val chess = gateway.channel("chess", "Chess Club")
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
        val chess = gateway.channel("chess")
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

        assertEquals(listOf("d", "b", "a"), builder.takeQueue().map { it.videoId })
        assertEquals(emptyList(), builder.queue.value)
        assertEquals(emptyList(), builder.takeQueue())
    }
}
