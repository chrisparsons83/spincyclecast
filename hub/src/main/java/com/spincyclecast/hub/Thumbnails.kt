package com.spincyclecast.hub

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.annotation.ExperimentalCoilApi
import coil3.compose.AsyncImage
import coil3.network.CacheStrategy
import coil3.network.NetworkRequest
import coil3.network.NetworkResponse
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.Options
import com.spincyclecast.design.Palette
import com.spincyclecast.design.glass
import okhttp3.Call
import okhttp3.OkHttpClient

/** Where YouTube serves a video's 320×180 picture: a public address, asked for without the rider's sign-in. */
fun thumbnailUrl(videoId: String) = "https://i.ytimg.com/vi/$videoId/mqdefault.jpg"

/**
 * The app's image loader: Coil with its memory and disk caches, over a plain
 * HTTP client that knows nothing of the rider's YouTube account. Only pictures
 * that arrived are cached, so a failed one is asked for again the next time.
 */
@OptIn(ExperimentalCoilApi::class)
fun thumbnailLoader(context: PlatformContext, network: () -> Call.Factory = ::OkHttpClient): ImageLoader =
    ImageLoader.Builder(context)
        .components { add(OkHttpNetworkFetcherFactory(callFactory = network, cacheStrategy = { CachePicturesOnly })) }
        .build()

/** Coil's usual caching, less the error answers it would keep too: YouTube's 404 would then never be asked again. */
@OptIn(ExperimentalCoilApi::class)
private object CachePicturesOnly : CacheStrategy by CacheStrategy.DEFAULT {
    override suspend fun write(
        cacheResponse: NetworkResponse?,
        networkRequest: NetworkRequest,
        networkResponse: NetworkResponse,
        options: Options,
    ): CacheStrategy.WriteResult =
        if (networkResponse.code in 200 until 300) {
            CacheStrategy.DEFAULT.write(cacheResponse, networkRequest, networkResponse, options)
        } else {
            CacheStrategy.WriteResult.DISABLED
        }
}

/**
 * A video's picture with its length, or "Live", in the bottom corner. Until the
 * picture arrives, and if it never does, a glass box of the same size stands in.
 * The picture is left out of the semantics tree, so [onTap] has to repeat what a
 * button beside it does.
 */
@Composable
fun VideoThumbnail(
    videoId: String,
    durationSeconds: Int,
    live: Boolean,
    modifier: Modifier = Modifier,
    onTap: (() -> Unit)? = null,
) {
    val currentOnTap by rememberUpdatedState(onTap)
    val shape = MaterialTheme.shapes.small
    Box(
        modifier
            .size(THUMBNAIL_WIDTH, THUMBNAIL_HEIGHT)
            .clip(shape)
            .glass(shape)
            .then(if (onTap != null) Modifier.pointerInput(Unit) { detectTapGestures { currentOnTap?.invoke() } } else Modifier),
    ) {
        AsyncImage(
            model = thumbnailUrl(videoId),
            contentDescription = null,
            modifier = Modifier.matchParentSize(),
            contentScale = ContentScale.Crop,
        )
        Text(
            if (live) stringResource(R.string.live) else formatDuration(durationSeconds),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(4.dp)
                .background(Palette.ThumbnailLabelFill, MaterialTheme.shapes.extraSmall)
                .padding(horizontal = 4.dp),
        )
    }
}

/** 16:9, as the pictures are. */
private val THUMBNAIL_WIDTH = 96.dp
private val THUMBNAIL_HEIGHT = 54.dp
