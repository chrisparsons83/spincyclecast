package com.spincyclecast.shared.link

import com.spincyclecast.shared.HubMessage
import com.spincyclecast.shared.LinkJson
import com.spincyclecast.shared.LinkProtocol
import com.spincyclecast.shared.TvMessage
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.routing.routing
import io.ktor.server.websocket.DefaultWebSocketServerSession
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.WebSocketSession
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicReference

/**
 * The TV Companion's end of the link: a WebSocket server that one Ride Hub at
 * a time talks to. A new connection replaces the one before it, and there is
 * no auth. It answers each Ride Hub's Hello with its own protocol version and
 * hands [onMessage] everything a Ride Hub on the same version sends after it,
 * one message at a time and in order.
 */
class LinkServer(
    private val onMessage: suspend (HubMessage) -> Unit,
    private val protocolVersion: Int = LinkProtocol.VERSION,
) {
    private var server: EmbeddedServer<*, *>? = null
    private val current = AtomicReference<WebSocketSession?>(null)
    private val delivering = Mutex()

    /** Starts listening on [port], any free one by default; returns the port it listens on. */
    suspend fun start(port: Int = 0): Int {
        val started = embeddedServer(CIO, port = port) {
            install(WebSockets)
            routing { webSocket(LINK_PATH) { serve(this) } }
        }
        started.startSuspend(wait = false)
        server = started
        return started.engine.resolvedConnectors().first().port
    }

    /** Stops listening and drops the Ride Hub. */
    fun stop() {
        server?.stop(gracePeriodMillis = 0, timeoutMillis = STOP_TIMEOUT_MILLIS)
        server = null
    }

    private suspend fun serve(session: DefaultWebSocketServerSession) {
        current.getAndSet(session)?.close(CloseReason(CloseReason.Codes.NORMAL, "Replaced by a newer Ride Hub"))
        var sameVersion = false
        try {
            for (frame in session.incoming) {
                if (current.get() !== session) break
                val message = (frame as? Frame.Text)?.let { LinkJson.decodeHub(it.readText()) } ?: continue
                when {
                    message is HubMessage.Hello -> {
                        session.send(Frame.Text(LinkJson.encode(TvMessage.Hello(protocolVersion))))
                        sameVersion = message.protocolVersion == protocolVersion
                    }
                    // A Ride Hub on another version may mean something else by the same words.
                    sameVersion -> delivering.withLock { onMessage(message) }
                }
            }
        } finally {
            current.compareAndSet(session, null)
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 1_000L
    }
}

/** Where on the TV Companion the link's WebSocket listens. */
internal const val LINK_PATH = "/link"
