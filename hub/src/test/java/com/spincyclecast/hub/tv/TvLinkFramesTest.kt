package com.spincyclecast.hub.tv

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.spincyclecast.hub.R
import com.spincyclecast.hub.RideHub
import com.spincyclecast.hub.RideHubState
import com.spincyclecast.hub.ride.RideInProgress
import com.spincyclecast.hub.ride.RidePlan
import com.spincyclecast.hub.settings.MemoryRiderSettings
import com.spincyclecast.hub.signalBannerText
import com.spincyclecast.hub.stepNameRes
import com.spincyclecast.hub.storage.RideHubDatabase
import com.spincyclecast.hub.telemetry.SimulatedRide
import com.spincyclecast.hub.telemetry.SimulatedTelemetrySource
import com.spincyclecast.hub.telemetry.TestClock
import com.spincyclecast.hub.telemetry.TestWallClock
import com.spincyclecast.hub.telemetry.simulatedRide
import com.spincyclecast.shared.HubMessage
import com.spincyclecast.shared.TvMessage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * When [TvLink] sends Overlay Frames, driven by the test clock and a fake link
 * so delays and stalls happen in virtual time.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class TvLinkFramesTest {

    private val dispatcher = StandardTestDispatcher()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val database = Room.inMemoryDatabaseBuilder(context, RideHubDatabase::class.java)
        .setQueryCoroutineContext(dispatcher)
        .build()

    @AfterTest
    fun closeDatabase() = database.close()

    @Test
    fun `a slow frame send still reaches the TV on every second in order with none skipped`() = runTest(dispatcher) {
        val connection = connection()
        connection.onSend = { message ->
            if (message is HubMessage.OverlayFrame) delay(600.milliseconds)
        }
        val ride = startRide(
            simulatedRide { segment(10.seconds, watts = 150, cadenceRpm = 85.0, resistance = 30) },
            connection,
        )
        runCurrent()
        advance(5.6.seconds)

        assertEquals(
            listOf(1, 2, 3, 4, 5),
            connection.overlayFrames().map { it.elapsedSeconds },
            "each second once, in order, though each frame takes over half a second to build and send",
        )
        endRide(ride)
    }

    @Test
    fun `the frame for a second carries that second's Sample in its average watts and kcal`() = runTest(dispatcher) {
        val connection = connection()
        val ride = startRide(
            simulatedRide {
                segment(10.seconds, watts = 100, cadenceRpm = 80.0, resistance = 20)
                segment(5.seconds, watts = 600, cadenceRpm = 80.0, resistance = 20)
            },
            connection,
        )
        runCurrent()
        advance(11.seconds)

        val frame = connection.overlayFrames().last { it.elapsedSeconds == 11 }
        // Ten seconds at 100 W and this second's 600 W: 1600 W·s is 145 W average and 1.6 kJ, about 2 kcal.
        assertEquals(145, frame.averageWatts)
        assertEquals(2, frame.kcal)
        endRide(ride)
    }

    @Test
    fun `pausing and resuming each send a frame at once, without waiting for the next second`() = runTest(dispatcher) {
        val connection = connection()
        val ride = startRide(
            simulatedRide { segment(10.seconds, watts = 150, cadenceRpm = 85.0, resistance = 30) },
            connection,
        )
        runCurrent()
        advance(1.2.seconds)

        ride.rideHub.pause()
        runCurrent()
        val pausedAt = testScheduler.currentTime.milliseconds
        val paused = connection.overlayFramesWithTime().last()
        assertEquals(pausedAt, paused.first)
        assertTrue(paused.second.paused, "the frame sent at the pause says paused")

        advance(300.milliseconds)
        ride.rideHub.resume()
        runCurrent()
        val resumedAt = testScheduler.currentTime.milliseconds
        val resumed = connection.overlayFramesWithTime().last()
        assertEquals(resumedAt, resumed.first)
        assertFalse(resumed.second.paused, "the frame sent at the resume says running")
        endRide(ride)
    }

    @Test
    fun `a bike Signal Lost, each countdown step, the auto-pause and the bike coming back each send a frame at once`() =
        runTest(dispatcher) {
            val connection = connection()
            val ride = startRide(
                simulatedRide {
                    segment(2.seconds, watts = 150, cadenceRpm = 85.0, resistance = 30, heartRateBpm = 120)
                    segment(30.seconds, watts = null, cadenceRpm = 0.0, resistance = 0, heartRateBpm = 121)
                    segment(10.seconds, watts = 150, cadenceRpm = 85.0, resistance = 30, heartRateBpm = 120)
                },
                connection,
            )
            runCurrent()
            val recorder = ride.ride.recorder

            while (!recorder.signal.value.bikeLost) advance(100.milliseconds)
            val lostAt = testScheduler.currentTime.milliseconds
            val firstCountdown = recorder.signal.value.bikeAutoPauseInSeconds
            assertTrue(firstCountdown != null, "the countdown starts with the Signal Lost")
            assertTrue(
                connection.frameAt(lostAt) { it.bikeLost && it.banner == context.getString(R.string.signal_lost_bike_pausing, firstCountdown) },
                "the Signal Lost sent a frame at once: ${connection.sent}",
            )

            val countdowns = mutableListOf<Int>()
            var previous = firstCountdown
            while (!recorder.signal.value.autoPaused) {
                advance(100.milliseconds)
                val signal = recorder.signal.value
                val countdown = signal.bikeAutoPauseInSeconds
                if (countdown != null && countdown != previous) {
                    val now = testScheduler.currentTime.milliseconds
                    assertTrue(
                        connection.frameAt(now) {
                            it.banner == context.getString(R.string.signal_lost_bike_pausing, countdown)
                        },
                        "countdown $countdown sent a frame at once at $now: ${connection.sent}",
                    )
                    countdowns += countdown
                    previous = countdown
                }
            }
            assertEquals((9 downTo 1).toList(), countdowns, "every step of the countdown sent a frame")
            val pausedAt = testScheduler.currentTime.milliseconds
            assertTrue(
                connection.frameAt(pausedAt) { it.paused && it.banner == context.getString(R.string.signal_lost_bike_paused) },
                "the auto-pause sent a frame at once: ${connection.sent}",
            )

            while (recorder.signal.value.bikeLost || recorder.paused.value) advance(100.milliseconds)
            val backAt = testScheduler.currentTime.milliseconds
            assertTrue(
                connection.frameAt(backAt) {
                    !it.bikeLost && !it.paused && it.banner == context.getString(R.string.bike_back)
                },
                "the bike coming back sent a frame at once: ${connection.sent}",
            )
            endRide(ride)
        }

    @Test
    fun `an HR Strap Signal Lost and its coming back each send a frame at once`() = runTest(dispatcher) {
        val connection = connection()
        val ride = startRide(
            simulatedRide {
                segment(2.seconds, watts = 150, cadenceRpm = 85.0, resistance = 30, heartRateBpm = 120)
                segment(6.seconds, watts = 150, cadenceRpm = 85.0, resistance = 30)
                segment(5.seconds, watts = 150, cadenceRpm = 85.0, resistance = 30, heartRateBpm = 120)
            },
            connection,
        )
        runCurrent()
        val recorder = ride.ride.recorder

        while (!recorder.signal.value.hrStrapLost) advance(100.milliseconds)
        val lostAt = testScheduler.currentTime.milliseconds
        assertTrue(
            connection.frameAt(lostAt) {
                it.heartRateLost && !it.bikeLost && it.banner == context.getString(R.string.signal_lost_hr)
            },
            "the HR Strap Signal Lost sent a frame at once: ${connection.sent}",
        )

        while (recorder.signal.value.hrStrapLost) advance(100.milliseconds)
        val backAt = testScheduler.currentTime.milliseconds
        assertTrue(
            connection.frameAt(backAt) {
                !it.heartRateLost && it.heartRateBpm == 120 && it.banner == context.getString(R.string.hr_strap_back)
            },
            "the HR Strap coming back sent a frame at once: ${connection.sent}",
        )

        while (recorder.signal.value.hrStrapBack) advance(100.milliseconds)
        val backClearedAt = testScheduler.currentTime.milliseconds
        assertTrue(
            connection.frameAt(backClearedAt) { !it.heartRateLost && it.banner == null },
            "the back message clearing sent a frame at once: ${connection.sent}",
        )
        endRide(ride)
    }

    @Test
    fun `a new reading between ticks sends no frame by itself`() = runTest(dispatcher) {
        val connection = connection()
        val ride = startRide(
            simulatedRide {
                segment(500.milliseconds, watts = 100, cadenceRpm = 80.0, resistance = 20)
                segment(5.seconds, watts = 250, cadenceRpm = 90.0, resistance = 30)
            },
            connection,
        )
        runCurrent()
        advance(400.milliseconds)
        val framesBefore = connection.overlayFrames().size

        // The bike's new 250 W reading lands at 500 ms, between ride clock ticks.
        advance(200.milliseconds)
        assertEquals(framesBefore, connection.overlayFrames().size, "no frame from the reading itself")

        advance(400.milliseconds)
        assertEquals(framesBefore + 1, connection.overlayFrames().size, "the next frame is the ride clock's tick")
        assertEquals(250, connection.overlayFrames().last().watts)
        endRide(ride)
    }

    @Test
    fun `a ride paused for longer than 3 s keeps sending frames about once a second`() = runTest(dispatcher) {
        val connection = connection()
        val ride = startRide(
            simulatedRide { segment(10.seconds, watts = 150, cadenceRpm = 85.0, resistance = 30) },
            connection,
        )
        runCurrent()
        advance(500.milliseconds)

        ride.rideHub.pause()
        runCurrent()
        val pausedAt = testScheduler.currentTime.milliseconds
        advance(4.seconds)

        val pausedFrames = connection.overlayFramesWithTime().filter { it.first >= pausedAt }
        assertEquals(listOf(0, 1, 2, 3, 4).map { pausedAt + it.seconds }, pausedFrames.map { it.first })
        assertTrue(pausedFrames.all { it.second.paused && it.second.elapsedSeconds == 0 })
        endRide(ride)
    }

    @Test
    fun `after a send stalls for several seconds the next frame is the newest with no backlog`() = runTest(dispatcher) {
        val connection = connection()
        var stalled = false
        connection.onSend = { message ->
            if (message is HubMessage.OverlayFrame && message.elapsedSeconds == 2 && !stalled) {
                stalled = true
                delay(3.5.seconds)
            }
        }
        val ride = startRide(
            simulatedRide { segment(10.seconds, watts = 150, cadenceRpm = 85.0, resistance = 30) },
            connection,
        )
        runCurrent()
        advance(5.5.seconds)

        assertEquals(
            listOf(1, 2, 5),
            connection.overlayFrames().map { it.elapsedSeconds },
            "seconds 3 and 4 were missed while the link stalled, and the next frame was the newest, not a backlog",
        )
        endRide(ride)
    }

    private class Fixture(val rideHub: RideHub, val ride: RideInProgress)

    private suspend fun TestScope.startRide(script: SimulatedRide, connection: FakeTvConnection): Fixture {
        val clock = TestClock(testScheduler)
        val rideHub = RideHub(
            { SimulatedTelemetrySource(script, clock) },
            clock,
            TestWallClock(testScheduler),
            database.rides(),
            backgroundScope,
        )
        val link = TvLink(
            TvFinder { flowOf(TvAddress("127.0.0.1", 1)) },
            MemoryRiderSettings(),
            stepName = { context.getString(stepNameRes(it)) },
            signalBanner = { signalBannerText(it, context.resources) },
            connector = TvLinkConnector { _, _ -> TvLinkHandshake.Connected(connection) },
        )
        backgroundScope.launch { link.follow(rideHub.state) }
        rideHub.startRide(RidePlan.FreeRide, backgroundScope)
        val ride = assertIs<RideHubState.Riding>(rideHub.state.value).ride
        return Fixture(rideHub, ride)
    }

    private fun TestScope.connection(): FakeTvConnection =
        FakeTvConnection { testScheduler.currentTime.milliseconds }

    private fun TestScope.advance(time: Duration) {
        advanceTimeBy(time)
        runCurrent()
    }

    private fun TestScope.endRide(ride: Fixture) {
        ride.rideHub.endRide()
        runCurrent()
    }

    private class FakeTvConnection(private val now: () -> Duration) : TvLinkConnection {
        data class Sent(val at: Duration, val message: HubMessage)

        val sent = mutableListOf<Sent>()
        var onSend: suspend (HubMessage) -> Unit = {}
        private val _status = MutableStateFlow<TvMessage.Status?>(null)
        override val status: StateFlow<TvMessage.Status?> = _status
        private val _nowPlaying = MutableSharedFlow<TvMessage.NowPlaying>(replay = 1, extraBufferCapacity = 8)
        override val nowPlaying: SharedFlow<TvMessage.NowPlaying> = _nowPlaying
        private val closed = CompletableDeferred<Unit>()

        override suspend fun send(message: HubMessage) {
            onSend(message)
            sent += Sent(now(), message)
            if (message == HubMessage.RideEnded) closed.complete(Unit)
        }

        override suspend fun awaitClosed() = closed.await()

        override suspend fun close() {
            closed.complete(Unit)
        }

        fun overlayFrames(): List<HubMessage.OverlayFrame> =
            sent.mapNotNull { it.message as? HubMessage.OverlayFrame }

        fun overlayFramesWithTime(): List<Pair<Duration, HubMessage.OverlayFrame>> =
            sent.mapNotNull { sent ->
                (sent.message as? HubMessage.OverlayFrame)?.let { sent.at to it }
            }

        fun frameAt(at: Duration, predicate: (HubMessage.OverlayFrame) -> Boolean): Boolean =
            sent.any { it.at == at && (it.message as? HubMessage.OverlayFrame)?.let(predicate) == true }
    }
}
