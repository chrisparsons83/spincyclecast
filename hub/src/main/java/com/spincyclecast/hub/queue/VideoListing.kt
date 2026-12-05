package com.spincyclecast.hub.queue

import com.spincyclecast.hub.youtube.SearchLimitReached
import com.spincyclecast.hub.youtube.VideoDetails
import com.spincyclecast.hub.youtube.YouTubeSignInNeeded
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.IOException

/**
 * One source's videos, such as a channel page or Liked, fetched a page at a
 * time as the rider scrolls. The first page is fetched as soon as the listing
 * is opened.
 */
class VideoListing internal constructor(
    private val scope: CoroutineScope,
    /** One page of the source, from [pageToken] on, with unplayable videos already hidden. */
    private val fetchPage: suspend (pageToken: String?) -> Page,
) {
    private val _state = MutableStateFlow(Listing())
    val state: StateFlow<Listing> = _state.asStateFlow()

    private var nextPageToken: String? = null

    init {
        loadMore()
    }

    /**
     * Fetches the next page, as scrolling to the end does; retries a page that
     * failed, and is a no-op while a page is loading or once all are in.
     */
    fun loadMore() {
        val current = _state.value
        if (current.status == LoadStatus.Loading || !current.hasMore) return
        _state.value = current.copy(status = LoadStatus.Loading)
        scope.launch {
            _state.value = try {
                val page = fetchPage(nextPageToken)
                nextPageToken = page.nextPageToken
                // A playlist can hold a video twice, and search pages can overlap.
                val seen = current.videos.map { it.videoId }.toSet()
                Listing(
                    videos = current.videos + page.videos.filter { it.id !in seen }.distinctBy { it.id }.map { it.toVideo() },
                    status = LoadStatus.Loaded,
                    hasMore = page.nextPageToken != null,
                )
            } catch (_: YouTubeSignInNeeded) {
                current.copy(status = LoadStatus.NeedsSignIn)
            } catch (_: SearchLimitReached) {
                current.copy(status = LoadStatus.SearchLimitReached)
            } catch (_: IOException) {
                current.copy(status = LoadStatus.Failed)
            }
        }
    }

    /** One page of a source; [nextPageToken] is null on the last. */
    internal data class Page(val videos: List<VideoDetails>, val nextPageToken: String?)
}

/** What a [VideoListing] has loaded so far, and whether there is more to load. */
data class Listing(
    val videos: List<Video> = emptyList(),
    val status: LoadStatus = LoadStatus.NotLoaded,
    val hasMore: Boolean = true,
)
