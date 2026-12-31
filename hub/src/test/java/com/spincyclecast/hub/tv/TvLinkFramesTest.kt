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
import com.spincyclecast.shared.OverlaySide
import com.spincyclecast.shared.OverlayStatus
import com.spincyclecast.shared.PlaylistStatus
import com.spincyclecast.shared.TvMessage
import com.spincyclecast.shared.link.LinkClient
import com.spincyclecast.shared.link.LinkServer
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Delay
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.coroutines.CoroutineContext
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * When [TvLink] sends Overlay Frames, over the real link to the TV Companion's
 * end of it. The ride and the Ride Hub's end run on the test clock, so delays
 * and stalls happen in virtual time; [advance] waits at each step for the
 * frames just sent to cross the real socket.
 */
@OptIn(ExperimentalCoroutinesApi::class, InternalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class TvLinkFramesTest {

    private val dispatcher = StandardTestDispatcher()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val database = Room.inMemoryDatabaseBuilder(context, RideHubDatabase::class.java)
        .setQueryCoroutineContext(dispatcher)
        .build()

    /** What the TV Companion has received. */
    private val received = CopyOnWriteArrayList<HubMessage>()
    private val server: LinkServer = LinkServer(
        onMessage = { message ->
            received += message
            // Its status coming back shows the Ride Hub has its frame sending under way.
            if (message is HubMessage.StateSync) {
                server.send(TvMessage.Status(PlaylistStatus.None, OverlayStatus(true, OverlaySide.Right, visible = true)))
            }
        },
    )
    private val client = LinkClient()

    private data class Sent(val at: Duration, val frame: HubMessage.OverlayFrame)

    /** Each Overlay Frame the Ride Hub built, with when it built it. */
    private val sent = mutableListOf<Sent>()

    /** Runs between building a frame and sending it, to make that take time. */
    private var beforeSend: suspend (HubMessage.OverlayFrame) -> Unit = {}
    private var handedToSocket = 0
    private var writing = 0

    @AfterTest
    fun close() {
        client.close()
        server.stop()
        database.close()
    }

    @Test
    fun `a slow frame send still reaches the TV on every second in order with none skipped`() = runTest(dispatcher) {
        beforeSend = { delay(600.milliseconds) }
        val ride = startRide(simulatedRide { segment(10.seconds, watts = 150, cadenceRpm = 85.0, resistance = 30) })
        advance(5.6.seconds)

        assertEquals(
            listOf(1, 2, 3, 4, 5),
            overlayFrames().map { it.elapsedSeconds },
            "each second once, in order, though each frame takes over half a second to build and send",
        )
        endRide(ride)
    }

    @Test
    fun `the frame for a second carries that second's Sample in its watts, the last 30 seconds and kcal`() = runTest(dispatcher) {
        val ride = startRide(
            simulatedRide {
                segment(10.seconds, watts = 100, cadenceRpm = 80.0, resistance = 20)
                segment(5.seconds, watts = 600, cadenceRpm = 80.0, resistance = 20)
            },
        )
        advance(11.seconds)

        val frame = overlayFrames().last { it.elapsedSeconds == 11 }
        // The last three seconds were ridden at 100, 100 and 600 W.
        assertEquals(267, frame.watts)
        assertEquals(List(10) { 100 } + 267, frame.recentWatts)
        // Ten seconds at 100 W and this second's 600 W: 1.6 kJ, about 2 kcal.
        assertEquals(2, frame.kcal)
        endRide(ride)
    }

    @Test
    fun `a TV Companion joining mid-ride gets the last 30 seconds of watts and heart rate at once`() = runTest(dispatcher) {
        val ride = startRide(
            simulatedRide {
                segment(30.seconds, watts = 100, cadenceRpm = 80.0, resistance = 20, heartRateBpm = 110)
                segment(30.seconds, watts = 160, cadenceRpm = 85.0, resistance = 30, heartRateBpm = 120)
            },
            tvFoundAfter = 40.5.seconds,
        )

        val sync = received.filterIsInstance<HubMessage.StateSync>().single()
        assertEquals(40, sync.frame.elapsedSeconds)
        assertEquals(List(20) { 100 } + listOf(120, 140) + List(8) { 160 }, sync.frame.recentWatts)
        assertEquals(List(20) { 110 } + List(10) { 120 }, sync.frame.recentHeartRates)
        endRide(ride)
    }

    @Test
    fun `pausing and resuming each send a frame at once, without waiting for the next second`() = runTest(dispatcher) {
        val ride = startRide(simulatedRide { segment(10.seconds, watts = 150, cadenceRpm = 85.0, resistance = 30) })
        advance(1.2.seconds)

        ride.rideHub.pause()
        settle()
        val pausedAt = testScheduler.currentTime.milliseconds
        assertEquals(pausedAt, sent.last().at)
        assertTrue(overlayFrames().last().paused, "the frame sent at the pause says paused")

        advance(300.milliseconds)
        ride.rideHub.resume()
        settle()
        val resumedAt = testScheduler.currentTime.milliseconds
        assertEquals(resumedAt, sent.last().at)
        assertFalse(overlayFrames().last().paused, "the frame sent at the resume says running")
        endRide(ride)
    }

    @Test
    fun `a bike Signal Lost, each countdown step, the auto-pause and the bike coming back each send a frame at once`() =
        runTest(dispatcher) {
            val ride = startRide(
                simulatedRide {
                    segment(2.seconds, watts = 150, cadenceRpm = 85.0, resistance = 30, heartRateBpm = 120)
                    segment(30.seconds, watts = null, cadenceRpm = 0.0, resistance = 0, heartRateBpm = 121)
                    segment(10.seconds, watts = 150, cadenceRpm = 85.0, resistance = 30, heartRateBpm = 120)
                },
            )
            val recorder = ride.ride.recorder

            while (!recorder.signal.value.bikeLost) advance(100.milliseconds)
            val lostAt = testScheduler.currentTime.milliseconds
            val firstCountdown = recorder.signal.value.bikeAutoPauseInSeconds
            assertTrue(firstCountdown != null, "the countdown starts with the Signal Lost")
            assertTrue(
                frameAt(lostAt) { it.bikeLost && it.banner == context.getString(R.string.signal_lost_bike_pausing, firstCountdown) },
                "the Signal Lost sent a frame at once: $sent",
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
                        frameAt(now) { it.banner == context.getString(R.string.signal_lost_bike_pausing, countdown) },
                        "countdown $countdown sent a frame at once at $now: $sent",
                    )
                    countdowns += countdown
                    previous = countdown
                }
            }
            assertEquals((9 downTo 1).toList(), countdowns, "every step of the countdown sent a frame")
            val pausedAt = testScheduler.currentTime.milliseconds
            assertTrue(
                frameAt(pausedAt) { it.paused && it.banner == context.getString(R.string.signal_lost_bike_paused) },
                "the auto-pause sent a frame at once: $sent",
            )

            while (recorder.signal.value.bikeLost || recorder.paused.value) advance(100.milliseconds)
            val backAt = testScheduler.currentTime.milliseconds
            assertTrue(
                frameAt(backAt) { !it.bikeLost && !it.paused && it.banner == context.getString(R.string.bike_back) },
                "the bike coming back sent a frame at once: $sent",
            )

            // No frame is read half-way through a change.
            val frames = overlayFrames()
            assertEquals(
                emptyList(),
                frames.filter { it.bikeLost && (it.watts != null || it.knob != null || it.cadenceRpm != null) },
                "a lost bike's numbers are gone from the first frame that says so",
            )
            val pausingBanners = (1..10).map { context.getString(R.string.signal_lost_bike_pausing, it) }
            assertEquals(emptyList(), frames.filter { it.paused && it.banner in pausingBanners }, "paused yet still counting down")
            assertEquals(
                emptyList(),
                frames.filter { !it.paused && it.banner == context.getString(R.string.signal_lost_bike_paused) },
                "riding yet still saying paused",
            )
            endRide(ride)
        }

    @Test
    fun `an HR Strap Signal Lost and its coming back each send a frame at once`() = runTest(dispatcher) {
        val ride = startRide(
            simulatedRide {
                segment(2.seconds, watts = 150, cadenceRpm = 85.0, resistance = 30, heartRateBpm = 120)
                segment(6.seconds, watts = 150, cadenceRpm = 85.0, resistance = 30)
                segment(5.seconds, watts = 150, cadenceRpm = 85.0, resistance = 30, heartRateBpm = 120)
            },
        )
        val recorder = ride.ride.recorder

        while (!recorder.signal.value.hrStrapLost) advance(100.milliseconds)
        val lostAt = testScheduler.currentTime.milliseconds
        assertTrue(
            frameAt(lostAt) {
                it.heartRateLost && !it.bikeLost && it.banner == context.getString(R.string.signal_lost_hr)
            },
            "the HR Strap Signal Lost sent a frame at once: $sent",
        )

        while (recorder.signal.value.hrStrapLost) advance(100.milliseconds)
        val backAt = testScheduler.currentTime.milliseconds
        assertTrue(
            frameAt(backAt) {
                !it.heartRateLost && it.heartRateBpm == 120 && it.banner == context.getString(R.string.hr_strap_back)
            },
            "the HR Strap coming back sent a frame at once: $sent",
        )

        while (recorder.signal.value.hrStrapBack) advance(100.milliseconds)
        val backClearedAt = testScheduler.currentTime.milliseconds
        assertTrue(
            frameAt(backClearedAt) { !it.heartRateLost && it.banner == null },
            "the back message clearing sent a frame at once: $sent",
        )
        assertEquals(
            emptyList(),
            overlayFrames().filter { it.heartRateLost && it.heartRateBpm != null },
            "a lost strap's HR is gone from the first frame that says so",
        )
        endRide(ride)
    }

    @Test
    fun `a new reading between ticks sends no frame by itself`() = runTest(dispatcher) {
        val ride = startRide(
            simulatedRide {
                segment(500.milliseconds, watts = 100, cadenceRpm = 80.0, resistance = 20)
                segment(5.seconds, watts = 250, cadenceRpm = 90.0, resistance = 30)
            },
        )
        advance(400.milliseconds)
        val framesBefore = overlayFrames().size

        // The bike's new 250 W reading lands at 500 ms, between ride clock ticks.
        advance(200.milliseconds)
        assertEquals(framesBefore, overlayFrames().size, "no frame from the reading itself")

        advance(400.milliseconds)
        assertEquals(framesBefore + 1, overlayFrames().size, "the next frame is the ride clock's tick")
        assertEquals(250, overlayFrames().last().watts)
        endRide(ride)
    }

    @Test
    fun `a ride paused for longer than 3 s keeps sending frames about once a second`() = runTest(dispatcher) {
        val ride = startRide(simulatedRide { segment(10.seconds, watts = 150, cadenceRpm = 85.0, resistance = 30) })
        advance(500.milliseconds)

        ride.rideHub.pause()
        settle()
        val pausedAt = testScheduler.currentTime.milliseconds
        advance(4.seconds)

        val pausedFrames = sent.filter { it.at >= pausedAt }
        assertEquals(listOf(0, 1, 2, 3, 4).map { pausedAt + it.seconds }, pausedFrames.map { it.at })
        assertTrue(pausedFrames.all { it.frame.paused && it.frame.elapsedSeconds == 0 })
        endRide(ride)
    }

    @Test
    fun `after a send stalls for several seconds the next frame is the newest with no backlog`() = runTest(dispatcher) {
        var stalled = false
        beforeSend = { frame ->
            if (frame.elapsedSeconds == 2 && !stalled) {
                stalled = true
                delay(3.5.seconds)
            }
        }
        val ride = startRide(simulatedRide { segment(10.seconds, watts = 150, cadenceRpm = 85.0, resistance = 30) })
        advance(5.5.seconds)

        assertEquals(
            listOf(1, 2, 5),
            overlayFrames().map { it.elapsedSeconds },
            "seconds 3 and 4 were missed while the link stalled, and the next frame was the newest, not a backlog",
        )
        endRide(ride)
    }

    private class Fixture(val rideHub: RideHub, val ride: RideInProgress)

    /** Starts a Free Ride of [script], finds the TV Companion [tvFoundAfter] into it and waits until it has the ride. */
    private suspend fun TestScope.startRide(script: SimulatedRide, tvFoundAfter: Duration = Duration.ZERO): Fixture {
        val clock = TestClock(testScheduler)
        val rideHub = RideHub(
            { SimulatedTelemetrySource(script, clock) },
            clock,
            TestWallClock(testScheduler),
            database.rides(),
            backgroundScope,
        )
        val tv = TvAddress("127.0.0.1", server.start())
        val found = MutableStateFlow(tv.takeIf { tvFoundAfter == Duration.ZERO })
        val link = TvLink(
            TvFinder { found },
            MemoryRiderSettings(),
            stepName = { context.getString(stepNameRes(it)) },
            signalBanner = { signalBannerText(it, context.resources) },
            client = client,
            sendFrame = { session, frame ->
                sent += Sent(testScheduler.currentTime.milliseconds, frame)
                beforeSend(frame)
                handedToSocket++
                writing++
                session.send(frame)
                writing--
            },
        )
        backgroundScope.launch(ImmediateDispatcher(dispatcher)) { link.follow(rideHub.state) }
        rideHub.startRide(RidePlan.FreeRide, backgroundScope)
        val ride = assertIs<RideHubState.Riding>(rideHub.state.value).ride
        advanceTimeBy(tvFoundAfter)
        found.value = tv
        await("the ride to reach the TV Companion") { link.playlistStatus.value != null }
        return Fixture(rideHub, ride)
    }

    private fun overlayFrames(): List<HubMessage.OverlayFrame> = received.filterIsInstance<HubMessage.OverlayFrame>()

    /** Whether a frame matching [predicate] was built [at] that time and has reached the TV Companion. */
    private fun frameAt(at: Duration, predicate: (HubMessage.OverlayFrame) -> Boolean): Boolean =
        sent.any { it.at == at && predicate(it.frame) && it.frame in received }

    /** Moves the test clock on by [time], never past a ride clock tick without the frames before it being sent. */
    private fun TestScope.advance(time: Duration) {
        var left = time
        while (left > Duration.ZERO) {
            val step = minOf(left, 100.milliseconds)
            advanceTimeBy(step)
            settle()
            left -= step
        }
    }

    /** Runs what is due now, and waits in real time for the frames sent to cross the link. */
    private fun TestScope.settle() =
        await("the frames to cross the link") { writing == 0 && overlayFrames().size == handedToSocket }

    /** Waits in real time, leaving the test clock where it is. */
    private fun TestScope.await(what: String, condition: () -> Boolean) {
        val deadline = TimeSource.Monotonic.markNow() + WAIT
        while (true) {
            runCurrent()
            if (condition()) return
            assertTrue(deadline.hasNotPassedNow(), "Timed out waiting for $what; the TV Companion received: $received")
            Thread.sleep(1)
        }
    }

    private fun TestScope.endRide(ride: Fixture) {
        ride.rideHub.endRide()
        await("the ride end to reach the TV Companion") { HubMessage.RideEnded in received }
    }

    /**
     * Resumes coroutines inline on the test's thread, as the app's
     * `Dispatchers.Main.immediate` does on the main one, so a frame can be
     * read as early as it could be in the app.
     */
    @OptIn(InternalCoroutinesApi::class)
    private class ImmediateDispatcher(private val queued: TestDispatcher) :
        CoroutineDispatcher(),
        Delay by (queued as Delay) {
        private val thread = Thread.currentThread()

        override fun isDispatchNeeded(context: CoroutineContext) = Thread.currentThread() !== thread

        override fun dispatch(context: CoroutineContext, block: Runnable) = queued.dispatch(context, block)
    }
}
