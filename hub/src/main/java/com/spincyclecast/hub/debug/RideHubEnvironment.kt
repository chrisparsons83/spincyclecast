package com.spincyclecast.hub.debug

import com.spincyclecast.hub.RideHub
import com.spincyclecast.hub.RideHubState
import com.spincyclecast.hub.backup.Backups
import com.spincyclecast.hub.queue.RidePlaylists
import com.spincyclecast.hub.ride.NoRideAlerter
import com.spincyclecast.hub.ride.RideAlerter
import com.spincyclecast.hub.ride.recomputeSummaries
import com.spincyclecast.hub.settings.RiderSettings
import com.spincyclecast.hub.storage.RideDatabases
import com.spincyclecast.hub.storage.RideHubDatabase
import com.spincyclecast.hub.storage.RideMode
import com.spincyclecast.hub.storage.WatchProgress
import com.spincyclecast.hub.telemetry.BikeConnection
import com.spincyclecast.hub.telemetry.BikeStatus
import com.spincyclecast.hub.telemetry.DemoRide
import com.spincyclecast.hub.telemetry.MonotonicClock
import com.spincyclecast.hub.telemetry.RealTelemetrySource
import com.spincyclecast.hub.telemetry.ReplayTelemetrySource
import com.spincyclecast.hub.telemetry.SimulatedTelemetrySource
import com.spincyclecast.hub.telemetry.StrapConnection
import com.spincyclecast.hub.telemetry.StrapStatus
import com.spincyclecast.hub.telemetry.TelemetrySource
import com.spincyclecast.hub.workout.SteadyWattsLog
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.io.OutputStream
import java.time.Clock
import java.time.Instant

/** A recorded ride the replay source can play, as debug settings lists it. */
data class ReplayRide(
    val rideId: Long,
    val startedAt: Instant,
    val mode: RideMode,
    val secondsRidden: Int,
)

/**
 * What debug settings shows: the chosen source, the real rides to replay, and
 * whether it is busy. Until the first [RideHub] is published the saved choice
 * is still loading, and [choice] stands for no source: it is not Real, so the
 * bike isn't looked for before the rider's choice is known.
 */
data class DebugState(
    val choice: TelemetrySourceChoice = TelemetrySourceChoice.Simulated,
    val replayRides: List<ReplayRide> = emptyList(),
    val busy: Boolean = false,
)

/**
 * Owns which Telemetry Source and database the Ride Hub runs against (ADR
 * 0003). Real is the real database and the bike; Simulated and Replay seed and
 * use the Sandbox. Choosing one replaces the [RideHub] with one on the new
 * database, so the whole app moves together and a simulated ride can never
 * reach real history.
 *
 * Only one ride runs at a time, and the settings refuse to change under a ride.
 */
class RideHubEnvironment(
    private val databases: RideDatabases,
    private val settings: DebugSettings,
    /** The rider's settings; the Endurance HR band is saved on every Workout ride. */
    private val riderSettings: RiderSettings,
    private val clock: MonotonicClock,
    private val wallClock: Clock,
    private val scope: CoroutineScope,
    /** The real bike, which the real Telemetry Source reads from. */
    private val bike: BikeConnection,
    /** The real HR Strap, which the real Telemetry Source reads heart rate from. */
    private val strap: StrapConnection,
    /** Database files and whole-history queries run off the main thread; tests pass their dispatcher. */
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val alerter: RideAlerter = NoRideAlerter,
    /**
     * Writes each ride's Ride Queue to the rider's YouTube account, Sandbox
     * rides included, so they rehearse the TV end to end; null leaves YouTube
     * alone. A ride with no queue writes nothing.
     */
    private val ridePlaylists: RidePlaylists? = null,
) {
    private val backups = Backups(databases, riderSettings, ioDispatcher)

    private val _rideHub = MutableStateFlow<RideHub?>(null)

    /** The Ride Hub for the chosen source; null until the saved choice has loaded. */
    val rideHub: StateFlow<RideHub?> = _rideHub.asStateFlow()

    private val _steadyWatts = MutableStateFlow<SteadyWattsLog?>(null)

    /**
     * The Steady Watts change log on the database in use, so a Sandbox ride
     * scales from (and may change) the Sandbox's copy; null until opened.
     */
    val steadyWatts: StateFlow<SteadyWattsLog?> = _steadyWatts.asStateFlow()

    private val _debug = MutableStateFlow(DebugState())

    val debug: StateFlow<DebugState> = _debug.asStateFlow()

    /**
     * The bike's connection while the real source is chosen, keeping the bike
     * connected while collected; null on a Sandbox source, which needs no bike.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val bikeStatus: Flow<BikeStatus?> = _debug
        .map { it.choice == TelemetrySourceChoice.Real }
        .distinctUntilChanged()
        .flatMapLatest { real -> if (real) bike.watch() else flowOf(null) }

    /**
     * The HR Strap's connection while the real source is chosen, keeping the
     * strap connected while collected; null on a Sandbox source. The strap is
     * optional, so no status here ever stops a ride from starting.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val strapStatus: Flow<StrapStatus?> = _debug
        .map { it.choice == TelemetrySourceChoice.Real }
        .distinctUntilChanged()
        .flatMapLatest { real -> if (real) strap.watch() else flowOf(null) }

    private val activeDatabase = MutableStateFlow<RideHubDatabase?>(null)

    /**
     * Every video's Watch Progress, by video ID, on the database in use, so
     * the builder marks what Sandbox rides watched only while on the Sandbox.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val watchProgress: Flow<Map<String, WatchProgress>> = activeDatabase
        .flatMapLatest { database -> database?.watchProgress()?.all() ?: flowOf(emptyList()) }
        .map { all -> all.associateBy { it.videoId } }
    private val changing = Mutex()

    init {
        scope.launch {
            changing.withLock { open(settings.telemetrySource.first(), persist = false) }
        }
    }

    /** Moves the app onto [choice]'s database and Telemetry Source, and remembers the choice. */
    suspend fun choose(choice: TelemetrySourceChoice) = whileBusy { open(choice, persist = true) }

    private suspend fun deleteSandboxPlaylists() {
        if (ridePlaylists != null && databases.sandboxExists()) ridePlaylists.deleteAll(databases.sandbox().rides())
    }

    /** Throws the Sandbox away, its rides' YouTube playlists too, and re-seeds it from the real history. */
    suspend fun resetSandbox() = whileBusy {
        deleteSandboxPlaylists()
        withContext(ioDispatcher) { databases.resetSandbox() }
        if (_debug.value.choice.usesSandbox) open(_debug.value.choice, persist = false)
    }

    /** Writes the backup zip (the real history and the rider's settings, never the Sandbox) to [out]; does not close it. */
    suspend fun exportBackup(out: OutputStream) = changing.withLock { backups.export(out) }

    /**
     * Replaces the real history and the rider's settings with the backup zip
     * read from [input], and moves the app onto the restored history. A zip that
     * is not a usable backup throws [BackupException] and changes nothing. The
     * Sandbox is thrown away, its rides' YouTube playlists too, and re-seeds
     * from the restored history when next needed.
     */
    suspend fun restoreBackup(input: InputStream) = whileBusy {
        backups.restore(
            input,
            beforeReplacing = { deleteSandboxPlaylists() },
        )
        open(_debug.value.choice, persist = false)
    }

    /** Rebuilds every finished ride's summary on the database in use; returns how many rides it rebuilt. */
    suspend fun recomputeAllSummaries(): Int = whileBusy {
        withContext(ioDispatcher) { activeDatabase.value?.rides()?.let { recomputeSummaries(it) } ?: 0 }
    }

    /** Re-reads the real rides a replay can play, so one recorded since the last switch is listed. */
    suspend fun refreshReplayRides() = changing.withLock {
        _debug.value = _debug.value.copy(replayRides = replayRides())
    }

    /** Closes both database files; they reopen on the next use. */
    fun close() = databases.close()

    /** Runs a debug action under the lock, refused under a ride and shown as busy while it runs. */
    private suspend fun <T> whileBusy(action: suspend () -> T): T = changing.withLock {
        checkIdle()
        _debug.value = _debug.value.copy(busy = true)
        try {
            action()
        } finally {
            _debug.value = _debug.value.copy(busy = false)
        }
    }

    private suspend fun open(requested: TelemetrySourceChoice, persist: Boolean) {
        val choice = replayableOrSimulated(requested)
        val database = if (choice.usesSandbox) sandbox() else databases.real()
        val replayRides = replayRides()
        activeDatabase.value = database
        val steadyWatts = SteadyWattsLog(database.steadyWatts(), wallClock)
        _steadyWatts.value = steadyWatts
        // The choice goes out before its Ride Hub, so no screen ever shows a
        // Ride Hub beside the choice it replaced: a Sandbox warning on a real
        // ride, or none on a simulated one.
        _debug.value = _debug.value.copy(choice = choice, replayRides = replayRides)
        _rideHub.value = RideHub(
            newTelemetrySource(choice), clock, wallClock, database.rides(), scope, alerter,
            steadyWatts = steadyWatts::current,
            changeSteadyWatts = steadyWatts::change,
            hrBand = { riderSettings.enduranceHrBand.first() },
            steadyWattsChanges = { steadyWatts.changes.first() },
            ridePlaylists = ridePlaylists,
            watchProgress = database.watchProgress(),
        )
        if (persist) settings.setTelemetrySource(choice)
    }

    /** The Sandbox, seeded from the real history the first time it is needed. */
    private suspend fun sandbox(): RideHubDatabase {
        if (!databases.sandboxExists()) withContext(ioDispatcher) { databases.resetSandbox() }
        return databases.sandbox()
    }

    private fun newTelemetrySource(choice: TelemetrySourceChoice): () -> TelemetrySource = when (choice) {
        TelemetrySourceChoice.Real -> ({ RealTelemetrySource(bike, strap, clock) })
        TelemetrySourceChoice.Simulated -> ({ SimulatedTelemetrySource(DemoRide, clock) })
        is TelemetrySourceChoice.Replay -> {
            // Read the source ride only when the ride starts, and only ever read.
            { ReplayTelemetrySource({ databases.real().rides().samples(choice.rideId) }, clock) }
        }
    }

    /**
     * A replay whose source ride has been deleted or never recorded falls back
     * to the simulated source, so a ride meant for the Sandbox never records
     * into real history.
     */
    private suspend fun replayableOrSimulated(choice: TelemetrySourceChoice): TelemetrySourceChoice {
        if (choice !is TelemetrySourceChoice.Replay) return choice
        val rides = databases.real().rides()
        return if (rides.ride(choice.rideId) == null || rides.sampleCount(choice.rideId) == 0) {
            TelemetrySourceChoice.Simulated
        } else {
            choice
        }
    }

    private suspend fun replayRides(): List<ReplayRide> = withContext(ioDispatcher) {
        val rides = databases.real().rides()
        rides.allRides()
            .mapNotNull { ride ->
                val seconds = rides.sampleCount(ride.id)
                if (seconds == 0) {
                    null
                } else {
                    ReplayRide(rideId = ride.id, startedAt = ride.startedAt, mode = ride.mode, secondsRidden = seconds)
                }
            }
            .sortedByDescending { it.startedAt }
    }

    /** Changing the database under a live ride would strand its recording. */
    private fun checkIdle() {
        val hub = _rideHub.value ?: return
        check(hub.state.value == RideHubState.Start) { "End the ride before changing debug settings" }
    }
}
