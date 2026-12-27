package com.spincyclecast.hub

import androidx.test.core.app.ApplicationProvider
import coil3.ColorImage
import coil3.Image
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.decode.DataSource
import coil3.intercept.Interceptor
import coil3.request.ErrorResult
import coil3.request.ImageResult
import coil3.request.SuccessResult
import org.junit.rules.ExternalResource

/**
 * A fake image loader in place of the app's, so no test touches the network.
 * Every screen test that lists videos holds one as a rule.
 */
class FakeThumbnails : ExternalResource(), Interceptor {

    /** The address of every picture asked for, once per request. */
    val requested = mutableListOf<String>()

    /** The picture at an address; null fails the request, as a 404 or no network does. */
    var picture: (address: String) -> Image? = { ColorImage(0xFF336699.toInt(), width = 320, height = 180) }

    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val address = chain.request.data.toString()
        requested += address
        return picture(address)?.let { SuccessResult(it, chain.request, DataSource.NETWORK) }
            ?: ErrorResult(image = null, request = chain.request, throwable = IllegalStateException("No picture at $address"))
    }

    @OptIn(DelicateCoilApi::class)
    override fun before() {
        SingletonImageLoader.setUnsafe(
            ImageLoader.Builder(ApplicationProvider.getApplicationContext()).components { add(this@FakeThumbnails) }.build(),
        )
    }

    @OptIn(DelicateCoilApi::class)
    override fun after() = SingletonImageLoader.reset()
}
