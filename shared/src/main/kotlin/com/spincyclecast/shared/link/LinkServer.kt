package com.spincyclecast.shared.link

import com.spincyclecast.shared.HubMessage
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
import io.ktor.websocket.WebSocketSession
import io.ktor.websocket.close
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicReference

/**
 * The TV Companion's end of the link: a WebSocket server that one Ride Hub at
 * a time talks to. A new connection replaces the one before it, and there is
 * no auth. It answers each Ride Hub's Hello with its own protocol version,
 * calls [onHello] once that answer has gone to a Ride Hub on the same version
 * (so it can be greeted with how the TV stands before any ride), and hands
 * [onMessage] everything that Ride Hub sends after it, one message at a time
 * and in order. [send] answers that Ride Hub. It closes
 * the link once it has the ride end: the Ride Hub waits for that close rather
 * than closing first, since closing its end can drop what it last sent.
 */
class LinkServer(
    private val onMessage: suspend (HubMessage) -> Unit,
    private val protocolVersion: Int = LinkProtocol.VERSION,
    private val onHello: suspend () -> Unit = {},
) {
    private var server: EmbeddedServer<*, *>? = null

    /** The port this server listens on; 0 until it has started. */
    var port: Int = 0
        private set
    private val current = AtomicReference<WebSocketSession?>(null)

    /** The connected Ride Hub, once it has said hello on the same protocol version. */
    private val answering = AtomicReference<WebSocketSession?>(null)
    private val _hubConnected = MutableStateFlow(false)

    /** Whether a Ride Hub that said hello on the same protocol version is connected. */
    val hubConnected: StateFlow<Boolean> = _hubConnected.asStateFlow()
    private val delivering = Mutex()

    /**
     * Starts listening on [listenOn], any free one by default, which NSD advertises;
     * returns the port it listens on.
     */
    suspend fun start(listenOn: Int = 0): Int {
        val started = embeddedServer(CIO, port = listenOn) {
            install(WebSockets)
            routing { webSocket(LINK_PATH) { serve(this) } }
        }
        started.startSuspend(wait = false)
        server = started
        port = started.engine.resolvedConnectors().first().port
        return port
    }

    /**
     * Sends [message] to the Ride Hub connected on the same protocol version;
     * dropped when there is none, or when the link fails meanwhile.
     */
    suspend fun send(message: TvMessage) {
        val session = answering.get() ?: return
        runCatching { session.sendMessage(message) }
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
                val message = frame.hubMessage() ?: continue
                when {
                    message is HubMessage.Hello -> {
                        session.sendMessage(TvMessage.Hello(protocolVersion))
                        sameVersion = message.protocolVersion == protocolVersion
                        if (sameVersion) {
                            answering.set(session)
                            _hubConnected.value = true
                            delivering.withLock { onHello() }
                        }
                    }
                    // A Ride Hub on another version may mean something else by the same words.
                    sameVersion -> {
                        delivering.withLock { onMessage(message) }
                        if (message == HubMessage.RideEnded) {
                            session.close(CloseReason(CloseReason.Codes.NORMAL, "Ride ended"))
                            break
                        }
                    }
                }
            }
        } finally {
            current.compareAndSet(session, null)
            if (answering.compareAndSet(session, null)) _hubConnected.value = false
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 1_000L
    }
}

/** Where on the TV Companion the link's WebSocket listens. */
internal const val LINK_PATH = "/link"
