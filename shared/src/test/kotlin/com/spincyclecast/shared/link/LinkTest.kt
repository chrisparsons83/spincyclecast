package com.spincyclecast.shared.link

import com.spincyclecast.shared.HubMessage
import com.spincyclecast.shared.LinkProtocol
import com.spincyclecast.shared.OverlaySide
import com.spincyclecast.shared.OverlayStatus
import com.spincyclecast.shared.PlaylistStatus
import com.spincyclecast.shared.TvMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/** Both ends of the link, with the real messages over a real socket. */
class LinkTest {

    private val received = MutableStateFlow<List<HubMessage>>(emptyList())
    private val server = LinkServer(onMessage = { message -> received.value += message })
    private val clients = mutableListOf<LinkClient>()

    @AfterTest
    fun stop() {
        clients.forEach(LinkClient::close)
        server.stop()
    }

    @Test
    fun `messages after the hello reach the TV Companion in order`() = runBlocking {
        val port = server.start()
        val session = assertIs<Handshake.Connected>(client().connect(LOCALHOST, port)).session

        session.send(HubMessage.StateSync())
        session.send(HubMessage.OverlayFrame(watts = 150))

        assertEquals(listOf(HubMessage.StateSync(), HubMessage.OverlayFrame(150)), awaitReceived(2))
    }

    @Test
    fun `the newest Ride Hub replaces the one before it`() = runBlocking {
        val port = server.start()
        val first = assertIs<Handshake.Connected>(client().connect(LOCALHOST, port)).session
        val second = assertIs<Handshake.Connected>(client().connect(LOCALHOST, port)).session

        withTimeout(5.seconds) { first.awaitClosed() }
        second.send(HubMessage.OverlayFrame(watts = 200))

        assertEquals(listOf(HubMessage.OverlayFrame(200)), awaitReceived(1))
    }

    @Test
    fun `a Ride Hub on another protocol version is told the TV Companion's and the link stays open to a matching one`() = runBlocking {
        val port = server.start()

        val handshake = client(protocolVersion = 99).connect(LOCALHOST, port)

        assertEquals(Handshake.Mismatch(tvProtocolVersion = LinkProtocol.VERSION), handshake)
        val matched = assertIs<Handshake.Connected>(client().connect(LOCALHOST, port)).session
        matched.send(HubMessage.RideEnded)
        assertEquals(listOf(HubMessage.RideEnded), awaitReceived(1))
    }

    @Test
    fun `the TV Companion's status reaches the Ride Hub that said hello`() = runBlocking {
        val port = server.start()
        val session = assertIs<Handshake.Connected>(client().connect(LOCALHOST, port)).session
        // The server knows the Ride Hub once its hello is in; a message after it proves that.
        session.send(HubMessage.SkipVideo)
        awaitReceived(1)

        server.send(TvMessage.Status(PlaylistStatus.Opened, OverlayStatus(permissionGranted = true, OverlaySide.Right, visible = true)))

        assertEquals(TvMessage.Status(PlaylistStatus.Opened, OverlayStatus(permissionGranted = true, OverlaySide.Right, visible = true)), withTimeout(5.seconds) { session.status.first { it != null } })
    }

    @Test
    fun `a Ride Hub that says hello on the same version is greeted at once, and one on another version is not`() = runBlocking<Unit> {
        val hellos = MutableStateFlow(0)
        lateinit var greeting: LinkServer
        greeting = LinkServer(
            onMessage = {},
            onHello = {
                hellos.value++
                greeting.send(TvMessage.Status(PlaylistStatus.None, OverlayStatus(permissionGranted = false, OverlaySide.Right, visible = false)))
            },
        )
        try {
            val port = greeting.start()
            assertIs<Handshake.Mismatch>(client(protocolVersion = 99).connect(LOCALHOST, port))
            assertEquals(0, hellos.value)

            val session = assertIs<Handshake.Connected>(client().connect(LOCALHOST, port)).session

            val status = withTimeout(5.seconds) { session.status.first { it != null } }
            assertEquals(false, status?.overlay?.permissionGranted)
            assertEquals(1, hellos.value)
        } finally {
            greeting.stop()
        }
    }

    @Test
    fun `the TV Companion knows while a Ride Hub on the same version is connected`() = runBlocking<Unit> {
        val port = server.start()
        assertEquals(false, server.hubConnected.value)

        val session = assertIs<Handshake.Connected>(client().connect(LOCALHOST, port)).session
        withTimeout(5.seconds) { server.hubConnected.first { it } }
        session.close()

        withTimeout(5.seconds) { server.hubConnected.first { !it } }
    }

    @Test
    fun `the TV Companion closes the link once it has the ride end, so the Ride Hub never closes over its last message`() = runBlocking {
        val port = server.start()
        val session = assertIs<Handshake.Connected>(client().connect(LOCALHOST, port)).session

        session.send(HubMessage.OverlayFrame(watts = 150))
        session.send(HubMessage.RideEnded)

        withTimeout(5.seconds) { session.awaitClosed() }
        assertEquals(listOf(HubMessage.OverlayFrame(150), HubMessage.RideEnded), received.value)
    }

    @Test
    fun `a send waits while the network isn't taking it, so messages don't pile up behind a stalled link`() = runBlocking {
        val network = StallableNetwork(toPort = server.start())
        try {
            val session = assertIs<Handshake.Connected>(client().connect(LOCALHOST, network.port)).session
            network.stall()
            // Far more than the socket's buffers hold.
            val large = HubMessage.OpenPlaylist("x".repeat(1_000_000))

            var sent = 0
            withTimeoutOrNull(3.seconds) {
                repeat(32) {
                    session.send(large)
                    sent++
                }
            }

            assertTrue(sent < 32, "all $sent megabytes were taken though none could leave")
        } finally {
            network.close()
        }
    }

    /** The network between the two ends: passes bytes both ways until [stall] stops it taking the Ride Hub's. */
    private class StallableNetwork(private val toPort: Int) : AutoCloseable {
        // A small window, so a stall is felt by the sender after little more than its own buffer.
        private val listening = ServerSocket().apply {
            receiveBufferSize = 64 * 1024
            bind(InetSocketAddress(LOCALHOST, 0))
        }
        private val sockets = CopyOnWriteArrayList<Socket>()

        @Volatile
        private var stalled = false

        val port: Int = listening.localPort

        init {
            thread(isDaemon = true) {
                runCatching {
                    val hub = listening.accept().also(sockets::add)
                    val tv = Socket(LOCALHOST, toPort).also(sockets::add)
                    thread(isDaemon = true) { pass(hub, tv) { !stalled } }
                    pass(tv, hub) { true }
                }
            }
        }

        fun stall() {
            stalled = true
        }

        override fun close() {
            sockets.forEach(Socket::close)
            listening.close()
        }

        private fun pass(from: Socket, to: Socket, open: () -> Boolean) {
            runCatching {
                val buffer = ByteArray(8 * 1024)
                while (true) {
                    val count = from.getInputStream().read(buffer)
                    if (count < 0 || !open()) return
                    to.getOutputStream().write(buffer, 0, count)
                }
            }
        }
    }

    private fun client(protocolVersion: Int = LinkProtocol.VERSION) = LinkClient(protocolVersion).also { clients += it }

    private suspend fun awaitReceived(count: Int): List<HubMessage> =
        withTimeout(5.seconds) { received.first { it.size >= count } }

    private companion object {
        const val LOCALHOST = "127.0.0.1"
    }
}
