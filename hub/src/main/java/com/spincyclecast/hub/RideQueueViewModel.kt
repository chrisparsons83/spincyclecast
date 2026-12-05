package com.spincyclecast.hub

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.spincyclecast.hub.queue.Feed
import com.spincyclecast.hub.queue.FeedFilter
import com.spincyclecast.hub.queue.FeedVideo
import com.spincyclecast.hub.queue.QueueBuilder
import com.spincyclecast.hub.queue.QueuedVideo
import com.spincyclecast.hub.youtube.YouTubeGateway
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Clock

/**
 * The Ride Queue builder for wizard step 4 and the builder screen: the
 * subscriptions feed, the rider's feed filter and the queue for the next ride.
 */
class RideQueueViewModel(gateway: YouTubeGateway, wallClock: Clock) : ViewModel() {
    private val builder = QueueBuilder(gateway, wallClock, viewModelScope)

    val feed: StateFlow<Feed> = builder.feed

    val queue: StateFlow<List<QueuedVideo>> = builder.queue

    private val _filter = MutableStateFlow(FeedFilter())
    val filter: StateFlow<FeedFilter> = _filter.asStateFlow()

    fun refreshFeed() = builder.refreshFeed()

    fun setFilter(filter: FeedFilter) {
        _filter.value = filter
    }

    fun add(video: FeedVideo) = builder.add(video)

    fun remove(videoId: String) = builder.remove(videoId)

    fun move(from: Int, to: Int) = builder.move(from, to)

    /** Hands the queue to the ride starting now; the next ride starts with an empty one. */
    fun takeQueue(): List<QueuedVideo> = builder.takeQueue()
}
