package com.spincyclecast.hub.tv

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.spincyclecast.hub.RideHub
import com.spincyclecast.hub.RideHubState
import com.spincyclecast.hub.ride.RidePlan
import com.spincyclecast.hub.storage.RideHubDatabase
import com.spincyclecast.hub.telemetry.MonotonicClock
import com.spincyclecast.hub.telemetry.SimulatedTelemetrySource
import com.spincyclecast.hub.telemetry.simulatedRide
import com.spincyclecast.shared.HubMessage
import com.spincyclecast.shared.link.LinkServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Clock
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.nanoseconds
import kotlin.time.Duration.Companion.seconds

/**
 * Rides on the Ride Hub with the TV Companion's real end of the link listening,
 * so what is checked is what crossed the link. The link runs on real sockets,
 * so these rides run in real time, for a second or two each.
 */
@RunWith(RobolectricTestRunner::class)
class TvLinkRideTest {

    private val database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), RideHubDatabase::class.java)
        .build()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val clock = MonotonicClock { System.nanoTime().nanoseconds }
    private val script = simulatedRide { segment(10.minutes, watts = 150, cadenceRpm = 85.0, resistance = 30) }
    private val rideHub = RideHub({ SimulatedTelemetrySource(script, clock) }, clock, Clock.systemUTC(), database.rides(), scope)

    private val received = MutableStateFlow<List<HubMessage>>(emptyList())
    private val servers = mutableListOf<LinkServer>()

    @AfterTest
    fun stop() {
        scope.cancel()
        servers.forEach(LinkServer::stop)
        database.close()
    }

    @Test
    fun `the ride start, a frame a second with the live watts and the ride end reach the TV Companion`() = runBlocking {
        val tv = tvCompanion()
        val link = TvLink(TvFinder { flowOf(tv) })
        scope.launch { link.follow(rideHub.state) }

        rideHub.startRide(RidePlan.FreeRide, scope)
        await { HubMessage.OverlayFrame(watts = 150) in it }
        assertEquals(TvStatus.Connected, link.status.value)
        rideHub.endRide()
        await { it.lastOrNull() == HubMessage.RideEnded }

        val messages = received.value
        assertEquals(HubMessage.RideStarted, messages.first())
        assertTrue(messages.drop(1).dropLast(1).all { it is HubMessage.OverlayFrame }, "frames between start and end: $messages")
    }

    @Test
    fun `with no TV Companion found the chip says so and the ride records without waiting`() = runBlocking {
        val link = TvLink(TvFinder { flowOf(null) })
        scope.launch { link.follow(rideHub.state) }

        rideHub.startRide(RidePlan.FreeRide, scope)
        val ride = assertIs<RideHubState.Riding>(rideHub.state.value).ride
        withTimeout(5.seconds) { ride.recorder.secondsRidden.first { it >= 1 } }

        assertEquals(TvStatus.NotFound, link.status.value)
        rideHub.endRide()
    }

    @Test
    fun `a TV Companion on another protocol version is asked to update and the ride runs on the Ride Screen only`() = runBlocking {
        val tv = tvCompanion(protocolVersion = 2)
        val link = TvLink(TvFinder { flowOf(tv) })
        scope.launch { link.follow(rideHub.state) }

        rideHub.startRide(RidePlan.FreeRide, scope)
        withTimeout(5.seconds) { link.status.first { it == TvStatus.UpdateNeeded } }
        val ride = assertIs<RideHubState.Riding>(rideHub.state.value).ride
        withTimeout(5.seconds) { ride.recorder.secondsRidden.first { it >= 2 } }

        assertEquals(emptyList(), received.value)
        rideHub.endRide()
    }

    /** The TV Companion's end of the link, listening on localhost; returns where to find it. */
    private suspend fun tvCompanion(protocolVersion: Int = 1): TvAddress {
        val server = LinkServer(onMessage = { received.value += it }, protocolVersion = protocolVersion)
        servers += server
        return TvAddress("127.0.0.1", server.start())
    }

    private suspend fun await(condition: (List<HubMessage>) -> Boolean) {
        withTimeout(5.seconds) { received.first(condition) }
    }
}
