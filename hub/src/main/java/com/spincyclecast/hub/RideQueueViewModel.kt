package com.spincyclecast.hub

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.spincyclecast.hub.queue.FallbackNotice
import com.spincyclecast.hub.queue.Feed
import com.spincyclecast.hub.queue.FeedFilter
import com.spincyclecast.hub.queue.LengthFilter
import com.spincyclecast.hub.queue.ListingState
import com.spincyclecast.hub.queue.OwnPlaylists
import com.spincyclecast.hub.queue.QueueBuilder
import com.spincyclecast.hub.queue.QueuedVideo
import com.spincyclecast.hub.queue.Video
import com.spincyclecast.hub.queue.VideoListing
import com.spincyclecast.hub.settings.FallbackChannel
import com.spincyclecast.hub.storage.WatchProgress
import com.spincyclecast.hub.youtube.Playlist
import com.spincyclecast.hub.youtube.YouTubeGateway
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import java.time.Clock

/**
 * The Ride Queue builder for wizard step 4 and the builder screen: the queue
 * for the next ride, and where the rider is browsing for videos (a source's
 * tab, and any channel or playlist opened from it).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RideQueueViewModel(
    gateway: YouTubeGateway,
    wallClock: Clock,
    region: String?,
    /** The rider's Fallback Channel as settings hold it now; null when none is chosen. */
    fallbackChannel: suspend () -> FallbackChannel? = { null },
    /** Every video's Watch Progress by video ID, from the database in use. */
    watchProgress: Flow<Map<String, WatchProgress>> = flowOf(emptyMap()),
) : ViewModel(), BuilderActions {
    private val builder = QueueBuilder(gateway, wallClock, region, viewModelScope, fallbackChannel)

    val queue: StateFlow<List<QueuedVideo>> = builder.queue

    /** Why the Fallback Channel isn't ending the queue though the rider chose one; null otherwise. */
    val fallbackNotice: StateFlow<FallbackNotice?> = builder.fallbackNotice

    /** Every video's Watch Progress by video ID, for the watched marks and the coverage meter. */
    val watchProgress: StateFlow<Map<String, WatchProgress>> =
        watchProgress.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    private val feedFilter = MutableStateFlow(FeedFilter())

    private val navigation = MutableStateFlow(Navigation(SourceTab.Feed, listOf(BuilderPage.Feed)))

    private val listing: StateFlow<ListingState?> = navigation
        .flatMapLatest { it.pages.last().listing?.state ?: flowOf(null) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Everything the builder's sources show, below the queue. */
    val sources: StateFlow<BuilderSources> =
        combine(navigation, builder.feed, feedFilter, builder.ownPlaylists, listing) { navigation, feed, filter, playlists, listing ->
            BuilderSources(navigation.tab, navigation.pages.last(), navigation.pages.size > 1, feed, filter, playlists, listing)
        }.stateIn(viewModelScope, SharingStarted.Eagerly, BuilderSources())

    override fun refreshFeed() = builder.refreshFeed()

    /** Fetches the whole feed, for the channels Settings lists, unless they are in; see [QueueBuilder.loadSubscriptions]. */
    fun loadSubscriptions() = builder.loadSubscriptions()

    override fun refreshOwnPlaylists() = builder.refreshOwnPlaylists()

    /** Looks up the Fallback Channel's current live stream and ends the queue with it; see [QueueBuilder.refreshFallback]. */
    fun refreshFallback() = builder.refreshFallback()

    /** Once the rider has signed in, loads the feed and whatever is showing again. */
    fun onSignedIn() {
        builder.onSignedIn()
        loadMore()
    }

    override fun setFilter(filter: FeedFilter) {
        feedFilter.value = filter
    }

    override fun openTab(tab: SourceTab) {
        val page = when (tab) {
            SourceTab.Feed -> BuilderPage.Feed
            SourceTab.Channels -> BuilderPage.Channels
            SourceTab.Playlists -> BuilderPage.Playlists.also { builder.loadOwnPlaylists() }
            SourceTab.Liked -> BuilderPage.Liked(builder.liked())
            SourceTab.Search -> BuilderPage.Search()
        }
        navigation.value = Navigation(tab, listOf(page))
    }

    override fun openChannel(channelId: String, title: String) {
        val top = navigation.value.pages.last()
        if (top is BuilderPage.Channel && top.channelId == channelId) return
        push(BuilderPage.Channel(channelId, title, builder.channelUploads(channelId)))
    }

    override fun openPlaylist(playlist: Playlist) = push(BuilderPage.Playlist(playlist, builder.playlist(playlist.id)))

    override fun search(query: String) = replaceTop<BuilderPage.Search> { page ->
        val trimmed = query.trim()
        if (trimmed.isEmpty()) page else BuilderPage.Search(trimmed, builder.search(trimmed))
    }

    override fun searchChannel(query: String) = replaceTop<BuilderPage.Channel> { page ->
        val trimmed = query.trim()
        page.copy(query = trimmed, results = trimmed.takeIf { it.isNotEmpty() }?.let { builder.channelSearch(page.channelId, it) })
    }

    override fun setChannelLength(length: LengthFilter?) = replaceTop<BuilderPage.Channel> { it.copy(length = length) }

    override fun loadMore() {
        navigation.value.pages.last().listing?.loadMore()
    }

    override fun back() = navigation.update { it.copy(pages = if (it.pages.size > 1) it.pages.dropLast(1) else it.pages) }

    override fun add(video: Video) = builder.add(video)

    override fun remove(videoId: String) = builder.remove(videoId)

    override fun move(from: Int, to: Int) = builder.move(from, to)

    /** Empties the queue once a ride has started with it; the next ride starts with an empty one. */
    fun clearQueue() = builder.clear()

    private fun push(page: BuilderPage) = navigation.update { it.copy(pages = it.pages + page) }

    private inline fun <reified T : BuilderPage> replaceTop(crossinline change: (T) -> BuilderPage) = navigation.update {
        val top = it.pages.last()
        if (top is T) it.copy(pages = it.pages.dropLast(1) + change(top)) else it
    }

    /** The tab chosen, and the pages opened under it, the showing one last. */
    private data class Navigation(val tab: SourceTab, val pages: List<BuilderPage>)
}

/** What the rider does in the builder. */
interface BuilderActions {
    fun refreshFeed()

    fun refreshOwnPlaylists()

    fun setFilter(filter: FeedFilter)

    /** Shows [tab], leaving any channel or playlist opened from the last one. */
    fun openTab(tab: SourceTab)

    /** Opens the page of the channel [channelId], from the feed, the channel list or any video. */
    fun openChannel(channelId: String, title: String)

    fun openPlaylist(playlist: Playlist)

    /** Searches YouTube from the Search tab; each search spends one of the day's 100. */
    fun search(query: String)

    /** Searches the open channel's whole history; a blank query goes back to its uploads. */
    fun searchChannel(query: String)

    fun setChannelLength(length: LengthFilter?)

    /** Fetches the next page of the showing listing, as scrolling to its end does; retries a failed one. */
    fun loadMore()

    /** Returns to the page the showing one was opened from. */
    fun back()

    fun add(video: Video)

    fun remove(videoId: String)

    /** Moves the queued video at [from] to [to], as dragging it does. */
    fun move(from: Int, to: Int)
}

/**
 * The sources the builder offers. Watch Later and the home feed aren't among
 * them: the YouTube Data API can't read either.
 */
enum class SourceTab { Feed, Channels, Playlists, Liked, Search }

/** Everything the builder's sources show: the chosen tab and page, and what they've loaded. */
data class BuilderSources(
    val tab: SourceTab = SourceTab.Feed,
    val page: BuilderPage = BuilderPage.Feed,
    /** Whether Back returns to an earlier page rather than leaving the builder. */
    val canGoBack: Boolean = false,
    val feed: Feed = Feed(),
    val feedFilter: FeedFilter = FeedFilter(),
    val ownPlaylists: OwnPlaylists = OwnPlaylists(),
    /** What the page's listing has loaded; null for a page that isn't one. */
    val listing: ListingState? = null,
)

/** What the builder shows below the queue: a source's tab, or a channel or playlist opened from one. */
sealed interface BuilderPage {
    /** The listing this page shows, if it shows one. */
    val listing: VideoListing? get() = null

    data object Feed : BuilderPage

    /** Every channel the rider subscribes to. */
    data object Channels : BuilderPage

    /** The rider's own playlists. */
    data object Playlists : BuilderPage

    data class Liked(override val listing: VideoListing) : BuilderPage

    /** The Search tab, with the last search's results once there is one. */
    data class Search(val query: String = "", override val listing: VideoListing? = null) : BuilderPage

    data class Playlist(val playlist: com.spincyclecast.hub.youtube.Playlist, override val listing: VideoListing) : BuilderPage

    /**
     * A channel's page: its uploads newest first, or what a search inside the
     * channel found, with the feed's length filters.
     */
    data class Channel(
        val channelId: String,
        val title: String,
        val uploads: VideoListing,
        val query: String = "",
        val results: VideoListing? = null,
        val length: LengthFilter? = null,
    ) : BuilderPage {
        override val listing: VideoListing get() = results ?: uploads
    }
}
