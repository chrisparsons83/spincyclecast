package com.spincyclecast.hub

import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** The app's own image loader, with the network answered from memory. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ThumbnailLoaderTest {

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    /** Every request that reached the network. */
    private val asked = mutableListOf<Request>()

    /** The status every picture is answered with; YouTube sends a JPEG even with its 404. */
    private var status = 200

    private val loader = thumbnailLoader(context) {
        OkHttpClient.Builder().addInterceptor { chain ->
            asked += chain.request()
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_2)
                .code(status)
                .message("")
                .body(jpeg().toResponseBody("image/jpeg".toMediaType()))
                .build()
        }.build()
    }.also { it.diskCache?.clear() } // on the JVM it outlives a test run

    private fun jpeg(): ByteArray = ByteArrayOutputStream().also {
        Bitmap.createBitmap(32, 18, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, it)
    }.toByteArray()

    private fun load(videoId: String) = runBlocking {
        loader.execute(ImageRequest.Builder(context).data(thumbnailUrl(videoId)).build())
    }

    @Test
    fun `a picture that arrived is kept, so it is asked for only once`() {
        assertIs<SuccessResult>(load("kept"))
        loader.memoryCache?.clear()
        assertIs<SuccessResult>(load("kept"))

        assertEquals(listOf("https://i.ytimg.com/vi/kept/mqdefault.jpg"), asked.map { it.url.toString() })
        assertEquals(null, asked.single().header("Authorization"))
    }

    @Test
    fun `a 404 is a failure despite the picture it carries, and is asked for again next time`() {
        status = 404

        assertIs<ErrorResult>(load("unknown"))
        assertIs<ErrorResult>(load("unknown"))

        assertEquals(2, asked.size)
    }
}
