package com.spincyclecast.hub.tv

import com.spincyclecast.hub.settings.MemoryRiderSettings
import com.spincyclecast.shared.HubMessage
import com.spincyclecast.shared.LinkProtocol
import com.spincyclecast.shared.OverlaySide
import com.spincyclecast.shared.OverlayStatus
import com.spincyclecast.shared.PlaylistStatus
import com.spincyclecast.shared.TvMessage
import com.spincyclecast.shared.link.LinkServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * The pre-ride check wizard step 4 runs, against the TV Companion's real end
 * of the link on localhost. It runs in real time, for a moment each.
 */
class TvLinkCheckTest {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val servers = mutableListOf<LinkServer>()
    private val received = CopyOnWriteArrayList<HubMessage>()

    /** Whether the TV Companions these tests start have the overlay permission. */
    private var tvOverlayPermission = true

    @AfterTest
    fun stop() {
        runBlocking { scope.coroutineContext.job.cancelAndJoin() }
        servers.forEach(LinkServer::stop)
    }

    @Test
    fun `a TV Companion on the same protocol version reads as connected without a ride, and is sent nothing`() = runBlocking {
        val tv = tvCompanion()
        val link = tvLink(TvFinder { flowOf(tv) })

        scope.launch { link.check() }

        awaitStatus(link, TvStatus.Connected)
        delay(300.milliseconds)
        assertEquals(emptyList(), received.toList())
    }

    @Test
    fun `with no TV Companion found the status is not found`() = runBlocking {
        val link = tvLink(TvFinder { flowOf(null) })

        scope.launch { link.check() }
        delay(200.milliseconds)

        assertEquals(TvStatus.NotFound, link.status.value)
    }

    @Test
    fun `a TV Companion whose link closes reads as not found, and connected again once it is back`() = runBlocking {
        val tv = tvCompanion()
        val link = tvLink(TvFinder { flowOf(tv) })
        scope.launch { link.check() }
        awaitStatus(link, TvStatus.Connected)

        dropTv(tv)
        awaitStatus(link, TvStatus.NotFound)
        tvCompanion(port = tv.port)

        awaitStatus(link, TvStatus.Connected)
    }

    @Test
    fun `a TV Companion NSD loses reads as not found, and connected again once it is found`() = runBlocking {
        val tv = tvCompanion()
        val found = MutableStateFlow<TvAddress?>(tv)
        val link = tvLink(TvFinder { found })
        scope.launch { link.check() }
        awaitStatus(link, TvStatus.Connected)

        found.value = null
        awaitStatus(link, TvStatus.NotFound)
        found.value = tv

        awaitStatus(link, TvStatus.Connected)
    }

    @Test
    fun `a TV Companion on another protocol version is asked to update and not retried`() = runBlocking {
        val tv = tvCompanion(protocolVersion = LinkProtocol.VERSION + 1)
        val retries = CopyOnWriteArrayList<Int>()
        val link = tvLink(TvFinder { flowOf(tv) }) { attempt ->
            retries += attempt
            50.milliseconds
        }

        scope.launch { link.check() }

        awaitStatus(link, TvStatus.UpdateNeeded)
        delay(300.milliseconds)
        assertEquals(emptyList(), retries.toList())
        assertEquals(TvStatus.UpdateNeeded, link.status.value)
    }

    @Test
    fun `a TV Companion without the overlay permission says so before a ride`() = runBlocking<Unit> {
        tvOverlayPermission = false
        val tv = tvCompanion()
        val link = tvLink(TvFinder { flowOf(tv) })

        scope.launch { link.check() }

        awaitStatus(link, TvStatus.Connected)
        withTimeout(WAIT) { link.overlay.first { it.permissionMissing } }
    }

    @Test
    fun `cancelling the check closes its connection and the status goes back to not found`() = runBlocking<Unit> {
        val tv = tvCompanion()
        val link = tvLink(TvFinder { flowOf(tv) })
        val checking = scope.launch { link.check() }
        awaitStatus(link, TvStatus.Connected)
        withTimeout(WAIT) { servers.last().hubConnected.first { it } }

        checking.cancelAndJoin()

        assertEquals(TvStatus.NotFound, link.status.value)
        withTimeout(WAIT) { servers.last().hubConnected.first { !it } }
    }

    private fun tvLink(finder: TvFinder, retryDelay: (Int) -> Duration = { 50.milliseconds }) = TvLink(
        finder,
        MemoryRiderSettings(),
        stepName = { it.name },
        signalBanner = { null },
        retryDelay = retryDelay,
    )

    private suspend fun awaitStatus(link: TvLink, expected: TvStatus) {
        withTimeout(WAIT) { link.status.first { it == expected } }
    }

    /**
     * The TV Companion's end of the link, listening on localhost, which
     * answers a hello with what it shows, as the TV Companion does; returns
     * where to find it.
     */
    private suspend fun tvCompanion(protocolVersion: Int = LinkProtocol.VERSION, port: Int = 0): TvAddress {
        lateinit var server: LinkServer
        val permission = tvOverlayPermission
        server = LinkServer(
            onMessage = { received += it },
            protocolVersion = protocolVersion,
            onHello = { server.send(TvMessage.Status(PlaylistStatus.None, OverlayStatus(permission, OverlaySide.Right, visible = false))) },
        )
        servers += server
        return TvAddress("127.0.0.1", server.start(listenOn = port))
    }

    /** Takes the TV Companion at [address] off the network, as a TV that was switched off. */
    private fun dropTv(address: TvAddress) {
        servers.last { it.port == address.port }.stop()
    }
}

/** How long a test waits on the real link; generous so a loaded CI runner passes, as a pass never waits it out. */
private val WAIT = 15.seconds
