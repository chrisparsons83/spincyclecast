package com.spincyclecast.hub

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.spincyclecast.design.CardShape
import com.spincyclecast.design.GlassCard
import com.spincyclecast.design.GlassIconButton
import com.spincyclecast.design.GradientButton
import com.spincyclecast.design.Palette
import com.spincyclecast.hub.queue.CoverageMeter
import com.spincyclecast.hub.queue.FallbackNotice
import com.spincyclecast.hub.queue.Feed
import com.spincyclecast.hub.queue.FeedFilter
import com.spincyclecast.hub.queue.LengthFilter
import com.spincyclecast.hub.queue.ListingState
import com.spincyclecast.hub.queue.LoadStatus
import com.spincyclecast.hub.queue.QueuedVideo
import com.spincyclecast.hub.queue.Video
import com.spincyclecast.hub.storage.WatchProgress
import com.spincyclecast.hub.youtube.Playlist

/**
 * The Ride Queue builder, full screen: the coverage meter, the queue (drag the
 * handle to reorder, swipe to remove), and below it the sources to pick from:
 * the subscriptions feed, the channel list, the rider's playlists, Liked and
 * search, with a channel's page a tap on its name away. Done returns to
 * wizard step 4; Back returns from a channel or playlist to where it opened.
 */
@Composable
fun RideQueueBuilderScreen(
    sources: BuilderSources,
    queue: List<QueuedVideo>,
    /** Null for a Free Ride, which has no length to cover. */
    rideLengthSeconds: Int?,
    actions: BuilderActions,
    onSignIn: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    /** Why the Fallback Channel isn't ending the queue, if the rider chose one; null otherwise. */
    fallbackNotice: FallbackNotice? = null,
    /** Every video's Watch Progress by video ID, for the watched marks and the meter. */
    watchProgress: Map<String, WatchProgress> = emptyMap(),
) {
    ScreenOrientation(Orientation.Portrait)
    BackHandler(enabled = sources.canGoBack) { actions.back() }
    val queuedIds = queue.map { it.videoId }.toSet()
    val videoRows = VideoRows(queuedIds, watchProgress, actions)
    Surface(modifier.fillMaxSize(), color = Color.Transparent) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(ScreenBodyInsets).padding(PAGE_PADDING)) {
            ScreenHeader(stringResource(R.string.ride_queue)) {
                GradientButton(onClick = onDone) { Text(stringResource(R.string.done)) }
            }
            Spacer(Modifier.height(12.dp))
            val meter = CoverageMeter(queue, rideLengthSeconds, watchProgress)
            SectionCard {
                CoverageMeterView(meter)
                QueueNotices(meter, fallbackNotice)
            }
            Spacer(Modifier.height(8.dp))
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                item(key = "queue-header") {
                    SectionHeader(stringResource(R.string.queued_count, queue.size))
                }
                if (queue.isEmpty()) {
                    item(key = "queue-empty") {
                        Text(
                            stringResource(R.string.queue_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Palette.TextSecondary,
                        )
                    }
                }
                items(queue, key = { "queued-${it.videoId}" }) { video ->
                    QueueRow(video, queue, watchProgress[video.videoId], onRemove = { actions.remove(video.videoId) }, onMove = actions::move)
                }
                item(key = "sources") {
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    SourceTabs(sources.tab, actions::openTab)
                }
                when (val page = sources.page) {
                    BuilderPage.Feed -> feedItems(sources.feed, sources.feedFilter, videoRows, onSignIn)
                    BuilderPage.Channels -> channelListItems(sources.feed, actions, onSignIn)
                    BuilderPage.Playlists -> playlistItems(sources, actions, onSignIn)
                    is BuilderPage.Liked -> listingItems(sources.listing, videoRows, onSignIn)
                    is BuilderPage.Search -> {
                        item(key = "search") {
                            SearchField(page.query, stringResource(R.string.search_youtube), actions::search)
                            Text(
                                stringResource(R.string.search_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = Palette.TextSecondary,
                            )
                        }
                        if (page.listing != null) listingItems(sources.listing, videoRows, onSignIn, spendsSearches = true)
                    }
                    is BuilderPage.Playlist -> {
                        item(key = "playlist-header") { OpenedPageHeader(page.playlist.title, actions::back) }
                        listingItems(sources.listing, videoRows, onSignIn)
                    }
                    is BuilderPage.Channel -> {
                        item(key = "channel-header-${page.channelId}") {
                            OpenedPageHeader(page.title, actions::back)
                            SearchField(page.query, stringResource(R.string.search_channel), actions::searchChannel)
                            LengthFilterChips(page.length, actions::setChannelLength)
                        }
                        listingItems(sources.listing, videoRows, onSignIn, length = page.length, spendsSearches = page.results != null)
                    }
                }
            }
        }
    }
}

/** The sources as chips; tapping one shows it. */
@Composable
private fun SourceTabs(tab: SourceTab, onOpenTab: (SourceTab) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (source in SourceTab.entries) {
            GlassFilterChip(
                selected = source == tab,
                onClick = { onOpenTab(source) },
                label = { Text(stringResource(sourceLabel(source))) },
            )
        }
    }
}

private fun sourceLabel(tab: SourceTab) = when (tab) {
    SourceTab.Feed -> R.string.source_feed
    SourceTab.Channels -> R.string.source_channels
    SourceTab.Playlists -> R.string.source_playlists
    SourceTab.Liked -> R.string.source_liked
    SourceTab.Search -> R.string.source_search
}

/** A channel's or playlist's title, with Back to the page it opened from. */
@Composable
private fun OpenedPageHeader(title: String, onBack: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        HeaderIconButton(R.drawable.ic_back, stringResource(R.string.back), onBack)
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

/** A one-line search box; it searches only when the rider presses Search, as each search counts. */
@Composable
private fun SearchField(query: String, label: String, onSearch: (String) -> Unit) {
    var text by rememberSaveable(query) { mutableStateOf(query) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            label = { Text(label) },
            singleLine = true,
            colors = glassTextFieldColors(),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearch(text) }),
            modifier = Modifier.weight(1f),
        )
        LinkButton(stringResource(R.string.search), onClick = { onSearch(text) })
    }
}

/**
 * How each source lists a video: marked watched or partly watched from
 * [watchProgress]; tap to queue or unqueue it, tap its channel to open the
 * channel's page.
 */
private class VideoRows(val queuedIds: Set<String>, val watchProgress: Map<String, WatchProgress>, val actions: BuilderActions)

private fun LazyListScope.videoItems(videos: List<Video>, rows: VideoRows) {
    items(videos, key = { "video-${it.videoId}" }) { video ->
        val queued = video.videoId in rows.queuedIds
        VideoRow(
            video,
            queued,
            rows.watchProgress[video.videoId],
            onClick = { if (queued) rows.actions.remove(video.videoId) else rows.actions.add(video) },
            onOpenChannel = { rows.actions.openChannel(video.channelId, video.channelTitle) },
        )
    }
}

private fun LazyListScope.feedItems(feed: Feed, filter: FeedFilter, rows: VideoRows, onSignIn: () -> Unit) {
    val shown = feed.videos.filter(filter::matches)
    item(key = "feed-header") {
        SectionHeader(stringResource(R.string.subscriptions_feed))
        FeedFilters(feed, filter, rows.actions::setFilter)
    }
    item(key = "feed-status") {
        LoadStatusRow(
            feed.status,
            loadingText = stringResource(R.string.feed_refreshing),
            emptyText = stringResource(R.string.feed_empty).takeIf { shown.isEmpty() },
            onSignIn = onSignIn,
            onRetry = rows.actions::refreshFeed,
        )
    }
    videoItems(shown, rows)
}

/** Every subscription by title; tapping one opens its page. */
private fun LazyListScope.channelListItems(feed: Feed, actions: BuilderActions, onSignIn: () -> Unit) {
    item(key = "channels-status") {
        LoadStatusRow(
            feed.status,
            loadingText = stringResource(R.string.feed_refreshing),
            emptyText = stringResource(R.string.channels_empty).takeIf { feed.subscriptions.isEmpty() },
            onSignIn = onSignIn,
            onRetry = actions::refreshFeed,
        )
    }
    items(feed.subscriptions, key = { "channel-${it.id}" }) { channel ->
        PickRow(channel.title, onClick = { actions.openChannel(channel.id, channel.title) })
    }
}

/** The rider's own playlists by title; tapping one opens it. */
private fun LazyListScope.playlistItems(sources: BuilderSources, actions: BuilderActions, onSignIn: () -> Unit) {
    val playlists = sources.ownPlaylists
    item(key = "playlists-status") {
        LoadStatusRow(
            playlists.status,
            loadingText = stringResource(R.string.playlists_loading),
            emptyText = stringResource(R.string.playlists_empty).takeIf { playlists.playlists.isEmpty() },
            onSignIn = onSignIn,
            onRetry = actions::refreshOwnPlaylists,
        )
    }
    items(playlists.playlists, key = { "playlist-${it.id}" }) { playlist: Playlist ->
        PickRow(
            playlist.title,
            detail = pluralStringResource(R.plurals.playlist_video_count, playlist.videoCount, playlist.videoCount),
            onClick = { actions.openPlaylist(playlist) },
        )
    }
}

/**
 * A listing's videos, only those of [length] when given, then its end: when
 * that scrolls into view and there's more, the next page loads. Search results
 * ([spendsSearches]) wait for a tap on More results instead, as each further
 * page is another of the day's searches.
 */
private fun LazyListScope.listingItems(
    listing: ListingState?,
    rows: VideoRows,
    onSignIn: () -> Unit,
    length: LengthFilter? = null,
    spendsSearches: Boolean = false,
) {
    if (listing == null) return
    val shown = listing.videos.filter { length == null || length.matches(it.durationSeconds) }
    videoItems(shown, rows)
    item(key = "listing-end") {
        if (listing.status == LoadStatus.Loaded && listing.hasMore && spendsSearches) {
            LinkButton(stringResource(R.string.more_results), onClick = rows.actions::loadMore)
        } else if (listing.status == LoadStatus.Loaded && listing.hasMore) {
            // Shown only while the end of the list is on screen, so a fresh one means the rider reached it.
            LaunchedEffect(Unit) { rows.actions.loadMore() }
            LoadingRow(stringResource(R.string.loading_videos))
        } else {
            LoadStatusRow(
                listing.status,
                loadingText = stringResource(R.string.loading_videos),
                emptyText = stringResource(R.string.listing_empty).takeIf { shown.isEmpty() },
                onSignIn = onSignIn,
                onRetry = rows.actions::loadMore,
            )
        }
    }
}

/** A channel or playlist to open. */
@Composable
private fun PickRow(title: String, onClick: () -> Unit, detail: String? = null) {
    GlassCard(Modifier.fillMaxWidth(), onClick = onClick) {
        Column(Modifier.padding(CARD_PADDING)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail != null) {
                Text(detail, style = MaterialTheme.typography.bodySmall, color = Palette.TextSecondary)
            }
        }
    }
}

/**
 * The coverage meter: one segment per queued video at its full length, against
 * the ride's length, with what is queued and any shortfall in words.
 */
@Composable
fun CoverageMeterView(meter: CoverageMeter, modifier: Modifier = Modifier) {
    val gap = with(LocalDensity.current) { SEGMENT_GAP.toPx() }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Canvas(Modifier.fillMaxWidth().height(14.dp).clip(MaterialTheme.shapes.extraSmall)) {
            val total = maxOf(meter.rideLengthSeconds ?: 0, meter.queuedSeconds, 1).toFloat()
            drawRect(Palette.Base, size = size)
            var x = 0f
            for ((index, meterSegment) in meter.segments.withIndex()) {
                if (meterSegment.seconds == 0) continue
                val width = size.width * meterSegment.seconds / total
                val bar = Size((width - gap).coerceAtLeast(1f), size.height)
                drawRect(if (index % 2 == 0) Palette.Accent else Palette.AccentText, topLeft = Offset(x, 0f), size = bar)
                if (meterSegment.hatched) {
                    // The Fallback Channel's stretch: diagonal stripes across its segment.
                    clipRect(left = x, top = 0f, right = x + bar.width, bottom = size.height) {
                        var stripe = x - size.height
                        while (stripe < x + bar.width) {
                            drawLine(Palette.Base, Offset(stripe, size.height), Offset(stripe + size.height, 0f), strokeWidth = 2.dp.toPx())
                            stripe += HATCH_SPACING.toPx()
                        }
                    }
                }
                x += width
            }
            meter.rideLengthSeconds?.let { ride ->
                val end = size.width * ride / total
                val mark = (end - gap / 2).coerceAtMost(size.width - gap)
                // Edged in the base colour, so the white mark shows inside a light segment too.
                drawRect(Palette.Base, topLeft = Offset(mark - gap, 0f), size = Size(gap * 3, size.height))
                drawRect(Palette.TextPrimary, topLeft = Offset(mark, 0f), size = Size(gap, size.height))
            }
        }
        val queued = formatDuration(meter.queuedSeconds)
        Text(
            meter.rideLengthSeconds?.let { stringResource(R.string.queued_of_ride, queued, formatDuration(it)) }
                ?: stringResource(R.string.queued_free_ride, queued),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

private val SEGMENT_GAP = 2.dp
private val HATCH_SPACING = 8.dp

/**
 * What the rider should know about the queue's make-up: how short it is of
 * the ride, any videos queued after a live stream (which fills the rest of
 * the ride, so they won't play unless it ends), and why the Fallback Channel
 * isn't ending the queue when the rider chose one. A short queue warns but
 * never blocks the start.
 */
@Composable
fun QueueNotices(meter: CoverageMeter, fallbackNotice: FallbackNotice?, modifier: Modifier = Modifier) {
    if (meter.shortBySeconds <= 0 && meter.videosAfterLive.isEmpty() && fallbackNotice == null) return
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (meter.shortBySeconds > 0) {
            Text(
                stringResource(R.string.queue_short, formatDuration(meter.shortBySeconds)),
                style = MaterialTheme.typography.bodyMedium,
                color = Palette.LostText,
            )
        }
        if (meter.videosAfterLive.isNotEmpty()) {
            Text(
                stringResource(R.string.queue_after_live, meter.videosAfterLive.joinToString(", ") { it.title }),
                style = MaterialTheme.typography.bodyMedium,
                color = Palette.LostText,
            )
        }
        when (fallbackNotice) {
            is FallbackNotice.NotLive -> Text(
                stringResource(R.string.fallback_not_live, fallbackNotice.channelTitle),
                style = MaterialTheme.typography.bodyMedium,
            )
            is FallbackNotice.LookupFailed -> Text(
                stringResource(R.string.fallback_lookup_failed, fallbackNotice.channelTitle),
                style = MaterialTheme.typography.bodyMedium,
            )
            null -> Unit
        }
    }
}

/** A chip that picks a source or a filter: glass, filled with the accent once [selected]. */
@Composable
private fun GlassFilterChip(selected: Boolean, onClick: () -> Unit, label: @Composable () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = label,
        colors = FilterChipDefaults.filterChipColors(
            containerColor = Palette.GlassTint,
            labelColor = Palette.TextPrimary,
            selectedContainerColor = Palette.Accent,
            selectedLabelColor = Palette.TextPrimary,
        ),
        border = FilterChipDefaults.filterChipBorder(enabled = true, selected = selected, borderColor = Palette.GlassHighlight),
    )
}

@Composable
private fun SectionHeader(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(vertical = 4.dp))
}

/**
 * A queued video: drag the handle up or down to move it, swipe it away to
 * remove it. Every queue row is the same height, so a drag past half a row
 * moves the video one place.
 */
@Composable
private fun QueueRow(
    video: QueuedVideo,
    queue: List<QueuedVideo>,
    progress: WatchProgress?,
    onRemove: () -> Unit,
    onMove: (from: Int, to: Int) -> Unit,
) {
    val currentQueue by rememberUpdatedState(queue)
    val currentOnMove by rememberUpdatedState(onMove)
    var dragOffset by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    val rowHeight = queueRowHeight()
    val rowHeightPx = with(LocalDensity.current) { rowHeight.toPx() }
    val dismissState = rememberSwipeToDismissBoxState()
    SwipeToDismissBox(
        state = dismissState,
        onDismiss = { onRemove() },
        backgroundContent = {
            // Only once swiped: at rest the glass row would show the red through.
            if (dismissState.dismissDirection != SwipeToDismissBoxValue.Settled) {
                Box(
                    Modifier.fillMaxSize().background(Palette.Lost, CardShape).padding(horizontal = CARD_PADDING),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    Text(stringResource(R.string.remove), color = Palette.Base)
                }
            }
        },
        modifier = Modifier
            .zIndex(if (dragging) 1f else 0f)
            .graphicsLayer { translationY = if (dragging) dragOffset else 0f },
    ) {
        // Dragged over the other rows, it is outlined and opaque, so their text doesn't show through.
        GlassCard(if (dragging) Modifier.background(Palette.Base, CardShape) else Modifier, selected = dragging) {
            Row(
                Modifier.fillMaxWidth().height(rowHeight).padding(end = 12.dp).semantics(mergeDescendants = true) {},
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(48.dp)
                        // The Fallback Channel's stream always ends the queue, so it has no handle.
                        .pointerInput(video.videoId, video.fallbackChannel) {
                            if (video.fallbackChannel) return@pointerInput
                            detectDragGestures(
                                onDragStart = { dragging = true },
                                onDragEnd = {
                                    dragging = false
                                    dragOffset = 0f
                                },
                                onDragCancel = {
                                    dragging = false
                                    dragOffset = 0f
                                },
                            ) { change, amount ->
                                change.consume()
                                dragOffset += amount.y
                                val index = currentQueue.indexOfFirst { it.videoId == video.videoId }
                                if (dragOffset > rowHeightPx / 2 && index < currentQueue.lastIndex && !currentQueue[index + 1].fallbackChannel) {
                                    currentOnMove(index, index + 1)
                                    dragOffset -= rowHeightPx
                                } else if (dragOffset < -rowHeightPx / 2 && index > 0) {
                                    currentOnMove(index, index - 1)
                                    dragOffset += rowHeightPx
                                }
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (!video.fallbackChannel) Text(DRAG_HANDLE, style = MaterialTheme.typography.titleMedium)
                }
                VideoEntry(
                    video.videoId, video.title, video.channelTitle, video.durationSeconds, video.live, Modifier.weight(1f),
                    fallbackChannel = video.fallbackChannel, progress = progress, markBesideChannel = true,
                )
            }
        }
    }
}

/**
 * The one height every queue row has, whatever its video: taller than
 * [MIN_QUEUE_ROW_HEIGHT] only when the phone's font size needs it to fit two
 * lines of title over the channel line.
 */
@Composable
private fun queueRowHeight(): Dp {
    val typography = MaterialTheme.typography
    return with(LocalDensity.current) {
        // From the font size, as Android enlarges big text by less than small and a line keeps its proportion to its font.
        fun line(style: TextStyle) = style.fontSize.toDp() * (style.lineHeight.value / style.fontSize.value)
        maxOf(MIN_QUEUE_ROW_HEIGHT, line(typography.bodyMedium) * 2 + line(typography.bodySmall) + QUEUE_ROW_PADDING * 2)
    }
}

private val MIN_QUEUE_ROW_HEIGHT = 72.dp
private val QUEUE_ROW_PADDING = 4.dp
private const val DRAG_HANDLE = "≡"

/**
 * A video as the builder and wizard step 4 list it: its [VideoThumbnail], with
 * the length or "Live" on it, beside its [VideoText].
 */
@Composable
fun VideoEntry(
    videoId: String,
    title: String,
    channel: String,
    durationSeconds: Int,
    live: Boolean,
    modifier: Modifier = Modifier,
    onThumbnailTap: (() -> Unit)? = null,
    onChannelClick: (() -> Unit)? = null,
    fallbackChannel: Boolean = false,
    progress: WatchProgress? = null,
    markBesideChannel: Boolean = false,
) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        VideoThumbnail(videoId, durationSeconds, live, onTap = onThumbnailTap)
        VideoText(title, channel, Modifier.weight(1f), onChannelClick, fallbackChannel, progress, markBesideChannel)
    }
}

/**
 * A video's title over its channel, marked watched or partly watched (with the time left)
 * from its Watch Progress; with [onChannelClick], tapping the channel line
 * opens the channel's page. A mark that doesn't fit beside the channel drops
 * below it, unless the row has no room for that: then the channel gives way.
 */
@Composable
private fun VideoText(
    title: String,
    channel: String,
    modifier: Modifier = Modifier,
    onChannelClick: (() -> Unit)? = null,
    /** The Fallback Channel's stream at the end of the queue. */
    fallbackChannel: Boolean = false,
    /** How far the rider has got into the video; null when never seen playing. */
    progress: WatchProgress? = null,
    /** For a row of fixed height, which has no room for the mark below the channel. */
    markBesideChannel: Boolean = false,
) {
    Column(modifier) {
        Text(title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        val mark = when {
            fallbackChannel -> stringResource(R.string.fallback_channel)
            progress?.watched == true -> stringResource(R.string.watched)
            progress?.partlyWatched == true -> stringResource(R.string.partly_watched, formatDuration(progress.secondsLeft))
            else -> null
        }
        val style = MaterialTheme.typography.bodySmall
        val color = if (onChannelClick != null) Palette.AccentText else Palette.TextSecondary
        val line = if (onChannelClick != null) Modifier.clickable(onClick = onChannelClick).padding(vertical = 4.dp) else Modifier
        val gap = Arrangement.spacedBy(4.dp)
        val channelText: @Composable (Modifier) -> Unit = {
            Text(channel, it, style = style, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val markText: @Composable () -> Unit = {
            if (mark != null) Text("· $mark", style = style, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (markBesideChannel) {
            Row(line, horizontalArrangement = gap) {
                channelText(Modifier.weight(1f, fill = false))
                markText()
            }
        } else {
            FlowRow(line, horizontalArrangement = gap) {
                channelText(Modifier)
                markText()
            }
        }
    }
}

/** The channel filter as a menu, and the three length filters as chips. */
@Composable
private fun FeedFilters(feed: Feed, filter: FeedFilter, onFilterChange: (FeedFilter) -> Unit) {
    var channelMenuOpen by remember { mutableStateOf(false) }
    val channelTitle = feed.channels.find { it.id == filter.channelId }?.title
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box {
            GlassFilterChip(
                selected = filter.channelId != null,
                onClick = { channelMenuOpen = true },
                label = { Text(channelTitle ?: stringResource(R.string.all_channels)) },
            )
            DropdownMenu(expanded = channelMenuOpen, onDismissRequest = { channelMenuOpen = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.all_channels)) },
                    onClick = {
                        onFilterChange(filter.copy(channelId = null))
                        channelMenuOpen = false
                    },
                )
                for (channel in feed.channels) {
                    DropdownMenuItem(
                        text = { Text(channel.title) },
                        onClick = {
                            onFilterChange(filter.copy(channelId = channel.id))
                            channelMenuOpen = false
                        },
                    )
                }
            }
        }
        LengthFilterChips(filter.length) { onFilterChange(filter.copy(length = it)) }
    }
}

/** The three length filters as chips; tapping the chosen one clears it. */
@Composable
private fun LengthFilterChips(length: LengthFilter?, onLengthChange: (LengthFilter?) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (option in LengthFilter.entries) {
            GlassFilterChip(
                selected = length == option,
                onClick = { onLengthChange(option.takeIf { it != length }) },
                label = { Text(stringResource(lengthFilterLabel(option))) },
            )
        }
    }
}

private fun lengthFilterLabel(length: LengthFilter) = when (length) {
    LengthFilter.Under20 -> R.string.length_under_20
    LengthFilter.From20To60 -> R.string.length_20_to_60
    LengthFilter.Over60 -> R.string.length_over_60
}

/**
 * Where a source's loading stands: loading, sign in, retry, the day's searches
 * used up, or [emptyText] when there is nothing to show.
 */
@Composable
internal fun LoadStatusRow(
    status: LoadStatus,
    loadingText: String,
    emptyText: String?,
    onSignIn: () -> Unit,
    onRetry: () -> Unit,
    signInText: String = stringResource(R.string.youtube_sign_in_needed),
) {
    when {
        status == LoadStatus.NeedsSignIn -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(signInText, style = MaterialTheme.typography.bodyMedium)
            GradientButton(onClick = onSignIn) { Text(stringResource(R.string.youtube_sign_in)) }
        }
        status == LoadStatus.Failed -> Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.feed_failed),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            LinkButton(stringResource(R.string.retry), onClick = onRetry)
        }
        status == LoadStatus.SearchLimitReached -> Text(
            stringResource(R.string.search_limit_reached),
            style = MaterialTheme.typography.bodyMedium,
        )
        status == LoadStatus.Loading || status == LoadStatus.NotLoaded -> LoadingRow(loadingText)
        emptyText != null -> Text(
            emptyText,
            style = MaterialTheme.typography.bodyMedium,
            color = Palette.TextSecondary,
        )
    }
}

@Composable
private fun LoadingRow(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
        Text(text, style = MaterialTheme.typography.bodySmall)
    }
}

/** A video from any source; tapping it queues it, or takes it back out once queued. */
@Composable
private fun VideoRow(video: Video, queued: Boolean, progress: WatchProgress?, onClick: () -> Unit, onOpenChannel: () -> Unit) {
    GlassCard(Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(8.dp).semantics(mergeDescendants = true) {},
            verticalAlignment = Alignment.CenterVertically,
        ) {
            VideoEntry(
                video.videoId, video.title, video.channelTitle, video.durationSeconds, video.live, Modifier.weight(1f),
                onThumbnailTap = onClick, onChannelClick = onOpenChannel, progress = progress,
            )
            Spacer(Modifier.width(8.dp))
            GlassIconButton(
                painterResource(if (queued) R.drawable.ic_check else R.drawable.ic_add),
                label = stringResource(if (queued) R.string.queued else R.string.add),
                onClick = onClick,
                selected = queued,
            )
        }
    }
}

@Preview(widthDp = 360, heightDp = 720)
@Composable
private fun RideQueueBuilderScreenPreview() {
    val videos = listOf(
        Video("a", "Rook endgames you must know", "chess", "Chess Club", 25 * 60, live = false),
        Video("b", "World Cup sprint, full race", "biathlon", "Biathlon World", 72 * 60, live = false),
        Video("c", "Opening traps", "chess", "Chess Club", 12 * 60, live = false),
    )
    RideHubTheme {
        RideQueueBuilderScreen(
            sources = BuilderSources(feed = Feed(videos, LoadStatus.Loaded)),
            queue = listOf(QueuedVideo("a", "Rook endgames you must know", "Chess Club", 25 * 60, live = false, fallbackChannel = false)),
            rideLengthSeconds = 45 * 60,
            actions = NoBuilderActions,
            onSignIn = {},
            onDone = {},
        )
    }
}

/** Builder actions that do nothing, for previews. */
private object NoBuilderActions : BuilderActions {
    override fun refreshFeed() = Unit
    override fun refreshOwnPlaylists() = Unit
    override fun setFilter(filter: FeedFilter) = Unit
    override fun openTab(tab: SourceTab) = Unit
    override fun openChannel(channelId: String, title: String) = Unit
    override fun openPlaylist(playlist: Playlist) = Unit
    override fun search(query: String) = Unit
    override fun searchChannel(query: String) = Unit
    override fun setChannelLength(length: LengthFilter?) = Unit
    override fun loadMore() = Unit
    override fun back() = Unit
    override fun add(video: Video) = Unit
    override fun remove(videoId: String) = Unit
    override fun move(from: Int, to: Int) = Unit
}
