package com.spincyclecast.shared.link

import com.spincyclecast.shared.HubMessage
import com.spincyclecast.shared.LinkJson
import com.spincyclecast.shared.LinkProtocol
import com.spincyclecast.shared.TvMessage
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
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
    private val http = HttpClient(CIO) { install(WebSockets) }

    /**
     * Connects to the TV Companion at [host]:[port] and says hello. Throws an
     * [IOException] when it can't be reached or doesn't answer the hello in time.
     */
    suspend fun connect(host: String, port: Int): Handshake {
        val socket = http.webSocketSession(host = host, port = port, path = LINK_PATH)
        try {
            val tvVersion = withTimeoutOrNull(HELLO_TIMEOUT) {
                socket.send(Frame.Text(LinkJson.encode(HubMessage.Hello(protocolVersion))))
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
            val message = (frame as? Frame.Text)?.let { LinkJson.decodeTv(it.readText()) }
            if (message is TvMessage.Hello) return message.protocolVersion
        }
        throw IOException("The TV Companion closed the link before saying hello")
    }

    private companion object {
        val HELLO_TIMEOUT = 5.seconds
    }
}

/** One open connection to the TV Companion, after the hello. */
class LinkSession internal constructor(private val socket: DefaultClientWebSocketSession) {

    /** Reads what the TV Companion sends, so the socket notices when it closes. */
    private val reading: Job = socket.launch {
        for (frame in socket.incoming) {
            // Nothing past the hello yet; the TV Companion's status arrives with the overlay cards.
        }
    }

    /** Sends [message]; throws once the link has closed. */
    suspend fun send(message: HubMessage) = socket.send(Frame.Text(LinkJson.encode(message)))

    /** Returns once the link has closed, from either end. */
    suspend fun awaitClosed() = reading.join()

    suspend fun close() = socket.close()
}
