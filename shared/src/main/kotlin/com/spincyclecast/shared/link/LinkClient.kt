package com.spincyclecast.shared.link

import com.spincyclecast.shared.HubMessage
import com.spincyclecast.shared.LinkProtocol
import com.spincyclecast.shared.TvMessage
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.websocket.close
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.Closeable
import java.io.IOException
import kotlin.time.Duration.Companion.seconds

/** How a connection to the TV Companion went, once both sides have said hello. */
sealed interface Handshake {
    /** Both apps speak the same protocol version: the ride can be sent over [session]. */
    class Connected(val session: LinkSession) : Handshake

    /** The TV Companion speaks another version; the connection is closed again. */
    data class Mismatch(val tvProtocolVersion: Int) : Handshake
}

/** The Ride Hub's end of the link: connects to the TV Companion's [LinkServer] as a WebSocket client. */
class LinkClient(private val protocolVersion: Int = LinkProtocol.VERSION) : Closeable {
    // A TV switched off at the wall never closes its socket; unanswered pings end the link so the Ride Hub retries.
    private val http = HttpClient(CIO) { install(WebSockets) { pingIntervalMillis = PING_INTERVAL.inWholeMilliseconds } }

    /**
     * Connects to the TV Companion at [host]:[port] and says hello. Throws an
     * [IOException] when it can't be reached or doesn't answer the hello in time.
     */
    suspend fun connect(host: String, port: Int): Handshake {
        val socket = http.webSocketSession(host = host, port = port, path = LINK_PATH)
        try {
            val tvVersion = withTimeoutOrNull(HELLO_TIMEOUT) {
                socket.sendMessage(HubMessage.Hello(protocolVersion))
                awaitHello(socket)
            } ?: throw IOException("The TV Companion didn't answer the hello")
            if (tvVersion != protocolVersion) {
                socket.close()
                return Handshake.Mismatch(tvVersion)
            }
            return Handshake.Connected(LinkSession(socket))
        } catch (e: Throwable) {
            socket.cancel()
            throw e
        }
    }

    override fun close() = http.close()

    private suspend fun awaitHello(socket: DefaultClientWebSocketSession): Int {
        for (frame in socket.incoming) {
            val message = frame.tvMessage()
            if (message is TvMessage.Hello) return message.protocolVersion
        }
        throw IOException("The TV Companion closed the link before saying hello")
    }

    private companion object {
        val HELLO_TIMEOUT = 5.seconds
        val PING_INTERVAL = 5.seconds
    }
}

/** One open connection to the TV Companion, after the hello. */
class LinkSession internal constructor(private val socket: DefaultClientWebSocketSession) {

    private val _status = MutableStateFlow<TvMessage.Status?>(null)

    /** The TV Companion's latest status; null until it has sent one on this link. */
    val status: StateFlow<TvMessage.Status?> = _status.asStateFlow()

    private val _nowPlaying = MutableSharedFlow<TvMessage.NowPlaying>(replay = 1, extraBufferCapacity = NOW_PLAYING_BUFFER)

    /**
     * Each thing the TV Companion says YouTube is playing on this link, in
     * order and none dropped (a video's last position arrives just before
     * the next video's first); a collector that starts late gets the latest.
     */
    val nowPlaying: SharedFlow<TvMessage.NowPlaying> = _nowPlaying.asSharedFlow()

    /** Reads what the TV Companion sends, so the socket notices when it closes. */
    private val reading: Job = socket.launch {
        for (frame in socket.incoming) {
            val message = frame.tvMessage()
            when (message) {
                is TvMessage.Status -> _status.value = message
                is TvMessage.NowPlaying -> _nowPlaying.emit(message)
                else -> Unit
            }
        }
    }

    /**
     * Sends [message], returning once it has been written to the socket; throws
     * once the link has closed. Ktor queues without limit, so without the wait
     * a sender would never feel a stalled link and messages would pile up.
     */
    suspend fun send(message: HubMessage) {
        socket.sendMessage(message)
        socket.flush()
    }

    /** Returns once the link has closed, from either end. */
    suspend fun awaitClosed() = reading.join()

    suspend fun close() = socket.close()

    private companion object {
        /** Room for the reports that arrive while the Ride Hub is still storing one; reading waits rather than drop any. */
        const val NOW_PLAYING_BUFFER = 8
    }
}
