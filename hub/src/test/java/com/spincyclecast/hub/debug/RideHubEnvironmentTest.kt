package com.spincyclecast.hub.debug

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.spincyclecast.hub.RideHub
import com.spincyclecast.hub.RideHubState
import com.spincyclecast.hub.queue.RidePlaylists
import com.spincyclecast.hub.queue.toQueuedVideo
import com.spincyclecast.hub.queue.toVideo
import com.spincyclecast.hub.ride.RidePlan
import com.spincyclecast.hub.ride.RideSummary
import com.spincyclecast.hub.ride.rideSummary
import com.spincyclecast.hub.settings.MemoryRiderSettings
import com.spincyclecast.hub.settings.RememberedBike
import com.spincyclecast.hub.settings.RememberedStrap
import com.spincyclecast.hub.storage.Pause
import com.spincyclecast.hub.storage.Ride
import com.spincyclecast.hub.storage.RideDatabases
import com.spincyclecast.hub.storage.RideMode
import com.spincyclecast.hub.storage.RideStatus
import com.spincyclecast.hub.storage.Sample
import com.spincyclecast.hub.telemetry.BikeConnection
import com.spincyclecast.hub.telemetry.BikeStatus
import com.spincyclecast.hub.telemetry.FakeBikeRadio
import com.spincyclecast.hub.telemetry.FakeStrapRadio
import com.spincyclecast.hub.telemetry.StrapConnection
import com.spincyclecast.hub.telemetry.StrapStatus
import com.spincyclecast.hub.telemetry.TestClock
import com.spincyclecast.hub.telemetry.TestWallClock
import com.spincyclecast.hub.youtube.FakeYouTubeGateway
import com.spincyclecast.shared.TvMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/**
 * The Telemetry Source + clock seam: a simulated or replayed ride drives the
 * whole Ride Hub against the Sandbox, and never writes to real history
 * (ADR 0003).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class RideHubEnvironmentTest {

    private val dispatcher = StandardTestDispatcher()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val realFile = "env-real-${UUID.randomUUID()}.db"
    private val sandboxFile = "env-sandbox-${UUID.randomUUID()}.db"
    private val databases = RideDatabases(context, realFile, sandboxFile, dispatcher)
    private val settings = MemoryDebugSettings(TelemetrySourceChoice.Real)
    private var environment: RideHubEnvironment? = null
    private val radio = FakeBikeRadio()
    private val strapRadio = FakeStrapRadio()
    private val riderSettings = MemoryRiderSettings()

    @AfterTest
    fun tearDown() {
        environment?.close()
        databases.close()
        for (name in listOf(realFile, sandboxFile)) context.deleteDatabase(name)
    }

    @Test
    fun `a simulated ride records into the Sandbox and never into real history`() = runTest(dispatcher) {
        val sourceRideId = seedRealRide()
        val realRides = databases.real().rides().allRides()
        val realSamples = databases.real().rides().samples(sourceRideId)
        val realPauses = databases.real().rides().pauses(sourceRideId)
        val environment = ready()

        select(environment, TelemetrySourceChoice.Simulated)
        startFreeRide(environment)
        advanceTimeBy(3.seconds)
        runCurrent()
        endRide(environment)

        assertEquals(realRides, databases.real().rides().allRides(), "real history is unchanged")
        assertEquals(realSamples, databases.real().rides().samples(sourceRideId), "real Samples are unchanged")
        assertEquals(realPauses, databases.real().rides().pauses(sourceRideId), "real pauses are unchanged")

        val sandboxRides = databases.sandbox().rides().allRides()
        assertEquals(2, sandboxRides.size, "the Sandbox keeps its seed plus the simulated ride")
        val simulated = sandboxRides.first { it.id != sourceRideId }
        assertEquals(3, databases.sandbox().rides().samples(simulated.id).size)
    }

    @Test
    fun `a replayed ride records the source Samples into the Sandbox and leaves real history untouched`() = runTest(dispatcher) {
        val sourceRideId = seedRealRide()
        val realRides = databases.real().rides().allRides()
        val realSamples = databases.real().rides().samples(sourceRideId)
        val realPauses = databases.real().rides().pauses(sourceRideId)
        val environment = ready()

        select(environment, TelemetrySourceChoice.Replay(sourceRideId))
        startFreeRide(environment)
        advanceTimeBy(3.seconds)
        runCurrent()
        endRide(environment)

        assertEquals(realRides, databases.real().rides().allRides(), "real history is unchanged")
        assertEquals(realSamples, databases.real().rides().samples(sourceRideId), "real Samples are unchanged")
        assertEquals(realPauses, databases.real().rides().pauses(sourceRideId), "real pauses are unchanged")

        val replayed = databases.sandbox().rides().allRides().first { it.id != sourceRideId }
        assertEquals(
            realSamples.map { it.copy(rideId = replayed.id) },
            databases.sandbox().rides().samples(replayed.id),
            "the replay records the source ride's Samples",
        )
    }

    @Test
    fun `a replay whose source ride is gone stays on the Sandbox and never records into real history`() =
        runTest(dispatcher) {
            seedRealRide()
            val realRides = databases.real().rides().allRides()
            settings.setTelemetrySource(TelemetrySourceChoice.Replay(rideId = 999))
            val environment = ready()

            assertEquals(TelemetrySourceChoice.Simulated, environment.debug.value.choice)
            startFreeRide(environment)
            advanceTimeBy(2.seconds)
            runCurrent()
            endRide(environment)

            assertEquals(realRides, databases.real().rides().allRides(), "real history is unchanged")
            assertEquals(2, databases.sandbox().rides().allRides().size, "the ride is recorded in the Sandbox")
        }

    @Test
    fun `the first Ride Hub appears with the saved choice already showing`() = runTest(dispatcher) {
        val environment = open()
        var choiceShown: TelemetrySourceChoice? = null
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            environment.rideHub.filterNotNull().first()
            choiceShown = environment.debug.value.choice
        }
        advanceUntilIdle()

        assertEquals(TelemetrySourceChoice.Real, choiceShown)
    }

    @Test
    fun `a saved simulated choice is still chosen after a restart`() = runTest(dispatcher) {
        settings.setTelemetrySource(TelemetrySourceChoice.Simulated)

        val environment = ready()

        assertEquals(TelemetrySourceChoice.Simulated, environment.debug.value.choice)
        assertEquals(TelemetrySourceChoice.Simulated, settings.telemetrySource.first())
    }

    @Test
    fun `a saved replay choice is still chosen after a restart`() = runTest(dispatcher) {
        val sourceRideId = seedRealRide()
        settings.setTelemetrySource(TelemetrySourceChoice.Replay(sourceRideId))

        val environment = ready()

        assertEquals(TelemetrySourceChoice.Replay(sourceRideId), environment.debug.value.choice)
        assertEquals(TelemetrySourceChoice.Replay(sourceRideId), settings.telemetrySource.first())
    }

    // The Ride Screen marks a ride from the chosen source, so a resumed ride is marked too.
    @Test
    fun `a simulated ride cut short by the app dying is resumed with the simulated source still chosen`() = runTest(dispatcher) {
        settings.setTelemetrySource(TelemetrySourceChoice.Simulated)
        val dying = CoroutineScope(coroutineContext + Job())
        currentHub(ready()).startRide(RidePlan.FreeRide, dying)
        advanceTimeBy(3.seconds)
        runCurrent()
        dying.cancel()

        val environment = ready()
        val offer = assertIs<RideHubState.ResumeOffer>(currentHub(environment).state.value)
        currentHub(environment).resumeRide(offer.ride.rideId, this)
        runCurrent()

        assertIs<RideHubState.Riding>(currentHub(environment).state.value)
        assertEquals(TelemetrySourceChoice.Simulated, environment.debug.value.choice)
        endRide(environment)
    }

    @Test
    fun `a replay of a ride with no Samples opens on the simulated source, in the Sandbox`() = runTest(dispatcher) {
        val emptyRideId = databases.real().rides().insert(
            Ride(
                startedAt = Instant.parse("2026-12-03T18:40:00Z"),
                timeZone = "America/Los_Angeles",
                mode = RideMode.FreeRide,
                actualLengthSeconds = 0,
                status = RideStatus.Complete,
            ),
        )
        settings.setTelemetrySource(TelemetrySourceChoice.Replay(emptyRideId))

        val environment = ready()

        assertEquals(TelemetrySourceChoice.Simulated, environment.debug.value.choice)
        assertTrue(databases.sandboxExists())
    }

    @Test
    fun `choosing real switches back to the real database`() = runTest(dispatcher) {
        seedRealRide()
        val environment = ready()

        select(environment, TelemetrySourceChoice.Simulated)
        select(environment, TelemetrySourceChoice.Real)
        connectBike(environment)

        startFreeRide(environment)
        advanceTimeBy(2.seconds)
        runCurrent()
        endRide(environment)

        assertEquals(2, databases.real().rides().allRides().size, "the ride is recorded in real history")
        assertEquals(1, databases.sandbox().rides().allRides().size, "the Sandbox still holds only its seed")
        assertEquals(TelemetrySourceChoice.Real, settings.telemetrySource.first(), "the choice is saved")
    }

    @Test
    fun `resetting the Sandbox discards its rides and re-seeds it from the real snapshot`() = runTest(dispatcher) {
        val sourceRideId = seedRealRide()
        val environment = ready()

        select(environment, TelemetrySourceChoice.Simulated)
        startFreeRide(environment)
        advanceTimeBy(2.seconds)
        runCurrent()
        endRide(environment)
        assertNotNull(environment.rideHub.value).done()
        val sandboxOnlyId = databases.sandbox().rides().allRides().first { it.id != sourceRideId }.id

        environment.resetSandbox()
        advanceUntilIdle()

        assertNull(databases.sandbox().rides().ride(sandboxOnlyId), "the Sandbox's own ride is discarded")
        assertEquals(
            databases.real().rides().allRides(),
            databases.sandbox().rides().allRides(),
            "the Sandbox is seeded from the real history again",
        )
    }

    @Test
    fun `a Sandbox ride keeps its Watch Progress in the Sandbox, and the builder reads it there`() = runTest(dispatcher) {
        val youTube = FakeYouTubeGateway()
        val video = youTube.upload(youTube.addChannel("chess", "Chess Club"), "opening", Instant.parse("2026-11-20T12:00:00Z"))
        seedRealRide()
        val environment = ready()

        select(environment, TelemetrySourceChoice.Simulated)
        currentHub(environment).startRide(RidePlan.FreeRide, this, listOf(video.toVideo().toQueuedVideo()))
        currentHub(environment).recordNowPlaying(TvMessage.NowPlaying("opening", "Chess Club", positionSeconds = 400, durationSeconds = 1800))
        endRide(environment)

        assertEquals(400, databases.sandbox().watchProgress().progress("opening")?.furthestSeconds)
        assertNull(databases.real().watchProgress().progress("opening"), "real Watch Progress is untouched")
        assertEquals(listOf("opening"), environment.watchProgress.first().keys.toList())
        currentHub(environment).done()
        select(environment, TelemetrySourceChoice.Real)
        assertEquals(emptyMap(), environment.watchProgress.first())
    }

    @Test
    fun `resetting the Sandbox deletes the playlists its rides wrote, and never a real ride's`() = runTest(dispatcher) {
        val youTube = FakeYouTubeGateway()
        val video = youTube.upload(youTube.addChannel("chess"), "opening", Instant.parse("2026-11-20T12:00:00Z"))
        val realRideId = seedRealRide()
        val realPlaylist = youTube.createPrivatePlaylist("Ride · Dec 3, 10:40 am")
        databases.real().rides().setPlaylistId(realRideId, realPlaylist)
        val environment = ready(RidePlaylists(youTube, region = "US"))

        select(environment, TelemetrySourceChoice.Simulated)
        currentHub(environment).startRide(RidePlan.FreeRide, this, listOf(video.toVideo().toQueuedVideo()))
        advanceTimeBy(2.seconds)
        runCurrent()
        endRide(environment)
        assertNotNull(environment.rideHub.value).done()
        assertEquals(2, youTube.privatePlaylists.size, "the Sandbox ride wrote its own and left the real ride's")

        environment.resetSandbox()
        advanceUntilIdle()

        assertEquals(listOf(realPlaylist), youTube.privatePlaylists.map { it.id })
        assertEquals(realPlaylist, databases.real().rides().ride(realRideId)?.playlistId)
    }

    @Test
    fun `recomputing all summaries rebuilds them from Samples`() = runTest(dispatcher) {
        val rideId = databases.real().rides().insert(
            Ride(
                startedAt = Instant.parse("2026-12-03T18:40:00Z"),
                timeZone = "America/Los_Angeles",
                mode = RideMode.FreeRide,
                actualLengthSeconds = 99,
                status = RideStatus.Complete,
                summary = RideSummary(
                    secondsRidden = 99,
                    kilojoules = 1.0,
                    kilocalories = 1.0,
                    averageWatts = null,
                    peakWatts = null,
                    averageHeartRateBpm = null,
                    maxHeartRateBpm = null,
                    averageCadenceRpm = null,
                ),
            ),
        )
        repeat(3) { second ->
            databases.real().rides().insert(
                Sample(rideId, second, watts = 100 + second, cadenceRpm = 80.0, resistance = 20, heartRateBpm = 110),
            )
        }
        val interrupted = Ride(
            startedAt = Instant.parse("2026-12-04T18:40:00Z"),
            timeZone = "America/Los_Angeles",
            mode = RideMode.FreeRide,
            status = RideStatus.Incomplete,
        )
        val environment = ready()
        // Recorded after the Ride Hub opened, so it is not offered for resume first.
        val interruptedId = databases.real().rides().insert(interrupted)
        databases.real().rides().insert(Sample(interruptedId, 0, watts = 100, cadenceRpm = 80.0, resistance = 20, heartRateBpm = 110))

        val rebuilt = environment.recomputeAllSummaries()

        assertEquals(1, rebuilt)
        val ride = assertNotNull(databases.real().rides().ride(rideId))
        assertEquals(rideSummary(databases.real().rides().samples(rideId)), ride.summary)
        assertEquals(3, ride.actualLengthSeconds)
        assertEquals(
            interrupted.copy(id = interruptedId),
            databases.real().rides().ride(interruptedId),
            "an interrupted ride keeps no summary until it is resumed or ended",
        )
    }

    @Test
    fun `refreshing lists a real ride recorded since the source was chosen`() = runTest(dispatcher) {
        val environment = ready()
        assertEquals(emptyList(), environment.debug.value.replayRides)

        val rideId = seedRealRide()
        environment.refreshReplayRides()

        assertEquals(listOf(rideId), environment.debug.value.replayRides.map { it.rideId })
    }

    @Test
    fun `changing the source under a ride is refused`() = runTest(dispatcher) {
        val environment = ready()
        select(environment, TelemetrySourceChoice.Simulated)
        startFreeRide(environment)
        runCurrent()
        assertIs<RideHubState.Riding>(currentHub(environment).state.value)

        assertFailsWith<IllegalStateException> { environment.choose(TelemetrySourceChoice.Real) }

        endRide(environment)
    }

    @Test
    fun `restoring a backup moves the app onto the restored history, and a Sandbox in use is re-seeded from it`() = runTest(dispatcher) {
        val keptRideId = seedRealRide()
        val environment = ready()
        val backup = ByteArrayOutputStream().also { environment.exportBackup(it) }.toByteArray()
        databases.real().rides().delete(keptRideId)
        select(environment, TelemetrySourceChoice.Simulated)
        startFreeRide(environment)
        advanceTimeBy(2.seconds)
        runCurrent()
        endRide(environment)
        currentHub(environment).done()
        val hubBefore = currentHub(environment)

        environment.restoreBackup(ByteArrayInputStream(backup))
        advanceUntilIdle()

        assertNotSame(hubBefore, currentHub(environment), "the app runs on a Ride Hub for the restored history")
        assertEquals(listOf(keptRideId), databases.real().rides().allRides().map { it.id })
        assertEquals(
            listOf(keptRideId),
            databases.sandbox().rides().allRides().map { it.id },
            "the Sandbox is seeded afresh from the restored history, its own ride gone",
        )
        assertEquals(TelemetrySourceChoice.Simulated, environment.debug.value.choice)
    }

    @Test
    fun `restoring under a ride is refused and leaves the history alone`() = runTest(dispatcher) {
        val rideId = seedRealRide()
        val environment = ready()
        val backup = ByteArrayOutputStream().also { environment.exportBackup(it) }.toByteArray()
        select(environment, TelemetrySourceChoice.Simulated)
        startFreeRide(environment)
        runCurrent()

        assertFailsWith<IllegalStateException> { environment.restoreBackup(ByteArrayInputStream(backup)) }
        assertEquals(listOf(rideId), databases.real().rides().allRides().map { it.id })

        endRide(environment)
    }

    @Test
    fun `on the real source a ride cannot start until the bike is connected`() = runTest(dispatcher) {
        val environment = ready()
        watchBike(environment)

        startFreeRide(environment)
        runCurrent()
        assertEquals(RideHubState.Start, currentHub(environment).state.value, "no bike, no ride")

        connectBike(environment)
        startFreeRide(environment)
        runCurrent()
        assertIs<RideHubState.Riding>(currentHub(environment).state.value)
        endRide(environment)
    }

    @Test
    fun `a real ride records the bike's watts, cadence and resistance`() = runTest(dispatcher) {
        val environment = ready()
        connectBike(environment)

        startFreeRide(environment)
        runCurrent()
        repeat(4) {
            radio.send(FRAME_66_RPM_12_20_W)
            advanceTimeBy(500)
            runCurrent()
        }
        endRide(environment)

        val ride = databases.real().rides().allRides().single()
        assertEquals(
            listOf(Triple(20, 66.0, 12), Triple(20, 66.0, 12)),
            databases.real().rides().samples(ride.id).map { Triple(it.watts, it.cadenceRpm, it.resistance) },
        )
    }

    @Test
    fun `a real ride records the strap's heart rate beside the bike's readings`() = runTest(dispatcher) {
        val environment = ready()
        connectBike(environment)
        connectStrap(environment)

        startFreeRide(environment)
        runCurrent()
        repeat(4) {
            radio.send(FRAME_66_RPM_12_20_W)
            strapRadio.sendHeartRate(124)
            advanceTimeBy(500)
            runCurrent()
        }
        endRide(environment)

        val ride = databases.real().rides().allRides().single()
        assertEquals(
            listOf(Pair(20, 124), Pair(20, 124)),
            databases.real().rides().samples(ride.id).map { Pair(it.watts, it.heartRateBpm) },
        )
    }

    @Test
    fun `a real ride without the strap runs on watts only and records heart rate empty`() = runTest(dispatcher) {
        val environment = ready()
        connectBike(environment)

        startFreeRide(environment)
        runCurrent()
        assertIs<RideHubState.Riding>(currentHub(environment).state.value, "the ride never waits for the strap")
        repeat(4) {
            radio.send(FRAME_66_RPM_12_20_W)
            advanceTimeBy(500)
            runCurrent()
        }
        endRide(environment)

        val ride = databases.real().rides().allRides().single()
        assertEquals(
            listOf<Int?>(null, null),
            databases.real().rides().samples(ride.id).map { it.heartRateBpm },
        )
    }

    @Test
    fun `a Sandbox source needs no strap either`() = runTest(dispatcher) {
        val environment = ready()
        select(environment, TelemetrySourceChoice.Simulated)
        val statuses = mutableListOf<StrapStatus?>()
        backgroundScope.launch { environment.strapStatus.collect { statuses += it } }
        runCurrent()

        assertEquals(listOf<StrapStatus?>(null), statuses)
        assertEquals(0, strapRadio.scans, "the strap is not looked for")
    }

    @Test
    fun `a Sandbox source needs no bike`() = runTest(dispatcher) {
        val environment = ready()
        select(environment, TelemetrySourceChoice.Simulated)
        val statuses = mutableListOf<BikeStatus?>()
        backgroundScope.launch { environment.bikeStatus.collect { statuses += it } }
        runCurrent()

        assertEquals(listOf<BikeStatus?>(null), statuses)
        assertEquals(0, radio.scans, "the bike is not looked for")
    }

    /** Keeps the bike connection up, as the wizard on screen does. */
    private fun TestScope.watchBike(environment: RideHubEnvironment) {
        backgroundScope.launch { environment.bikeStatus.collect {} }
        runCurrent()
    }

    /** Puts the remembered bike in range and connects to it, as the wizard on screen does. */
    private suspend fun TestScope.connectBike(environment: RideHubEnvironment) {
        radio.devices.value = listOf(FakeBikeRadio.Device(BIKE_ADDRESS, "ICSE"))
        riderSettings.setRememberedBike(RememberedBike(BIKE_ADDRESS, "ICSE"))
        watchBike(environment)
        advanceTimeBy(3.seconds)
        runCurrent()
        assertEquals(BIKE_ADDRESS, radio.connectedTo, "the bike is connected")
    }

    /** Puts the remembered strap in range and connects to it, as the wizard on screen does. */
    private suspend fun TestScope.connectStrap(environment: RideHubEnvironment) {
        strapRadio.devices.value = listOf(FakeStrapRadio.Device(STRAP_ADDRESS, "R+2.0 2204"))
        riderSettings.setRememberedStrap(RememberedStrap(STRAP_ADDRESS, "R+2.0 2204"))
        backgroundScope.launch { environment.strapStatus.collect {} }
        advanceTimeBy(3.seconds)
        runCurrent()
        assertEquals(STRAP_ADDRESS, strapRadio.connectedTo, "the strap is connected")
    }

    private suspend fun seedRealRide(): Long {
        val rides = databases.real().rides()
        val rideId = rides.insert(
            Ride(
                startedAt = Instant.parse("2026-12-03T18:40:00Z"),
                timeZone = "America/Los_Angeles",
                mode = RideMode.FreeRide,
                actualLengthSeconds = 3,
                status = RideStatus.Complete,
            ),
        )
        repeat(3) { second ->
            val gap = second == 1
            rides.insert(
                Sample(
                    rideId = rideId,
                    secondOffset = second,
                    watts = if (gap) null else 100 + second,
                    cadenceRpm = if (gap) null else 80.0 + second,
                    resistance = if (gap) null else 20 + second,
                    heartRateBpm = if (gap) null else 110 + second,
                ),
            )
        }
        rides.insert(
            Pause(
                rideId = rideId,
                startedAt = Instant.parse("2026-12-03T18:40:01Z"),
                endedAt = Instant.parse("2026-12-03T18:40:30Z"),
            ),
        )
        return rideId
    }

    /** Opens the environment and waits for its first Ride Hub. */
    private fun TestScope.ready(ridePlaylists: RidePlaylists? = null): RideHubEnvironment {
        val environment = open(ridePlaylists)
        advanceUntilIdle()
        assertNotNull(environment.rideHub.value, "the environment opened its first Ride Hub")
        return environment
    }

    /** The environment as the app launches it, its saved choice still loading. */
    private fun TestScope.open(ridePlaylists: RidePlaylists? = null): RideHubEnvironment {
        val environment = RideHubEnvironment(
            databases = databases,
            settings = settings,
            riderSettings = riderSettings,
            clock = TestClock(testScheduler),
            wallClock = TestWallClock(testScheduler),
            scope = this,
            bike = BikeConnection(radio, riderSettings, TestClock(testScheduler), backgroundScope),
            strap = StrapConnection(strapRadio, riderSettings, TestClock(testScheduler), backgroundScope),
            ioDispatcher = dispatcher,
            ridePlaylists = ridePlaylists,
        )
        this@RideHubEnvironmentTest.environment = environment
        return environment
    }

    private suspend fun TestScope.select(environment: RideHubEnvironment, choice: TelemetrySourceChoice) {
        environment.choose(choice)
        advanceUntilIdle()
        assertNotNull(environment.rideHub.value)
    }

    private suspend fun TestScope.startFreeRide(environment: RideHubEnvironment) {
        currentHub(environment).startRide(RidePlan.FreeRide, this)
    }

    private fun TestScope.endRide(environment: RideHubEnvironment) {
        currentHub(environment).endRide()
        advanceUntilIdle()
    }

    private fun currentHub(environment: RideHubEnvironment): RideHub =
        assertNotNull(environment.rideHub.value, "the environment has a Ride Hub")
}

private const val BIKE_ADDRESS = "C4:7F:51:00:12:34"
private const val STRAP_ADDRESS = "E8:11:22:33:44:55"

/** Captured on an IC Bike SE: 66 rpm, resistance 12, 20 W. */
private val FRAME_66_RPM_12_20_W = listOf(
    0xfe, 0x09, 0x2f, 0x05, 0x0b, 0x04, 0x84, 0x00, 0x6d, 0x00, 0xb9, 0x01, 0x00,
    0x0c, 0x00, 0x14, 0x00, 0x0f, 0x00, 0x02, 0x00, 0x55, 0x00, 0x01, 0x99, 0x00,
).map { it.toByte() }.toByteArray()

private class MemoryDebugSettings(initial: TelemetrySourceChoice) : DebugSettings {
    private val choice = MutableStateFlow(initial)
    override val telemetrySource: Flow<TelemetrySourceChoice> = choice
    override suspend fun setTelemetrySource(choice: TelemetrySourceChoice) {
        this.choice.value = choice
    }
}
