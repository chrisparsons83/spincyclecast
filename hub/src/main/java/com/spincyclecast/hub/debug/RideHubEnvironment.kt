package com.spincyclecast.hub.debug

import com.spincyclecast.hub.RideHub
import com.spincyclecast.hub.RideHubState
import com.spincyclecast.hub.ride.NoRideAlerter
import com.spincyclecast.hub.ride.RideAlerter
import com.spincyclecast.hub.ride.recomputeSummaries
import com.spincyclecast.hub.storage.RideDatabases
import com.spincyclecast.hub.storage.RideHubDatabase
import com.spincyclecast.hub.storage.RideMode
import com.spincyclecast.hub.telemetry.DemoRide
import com.spincyclecast.hub.telemetry.MonotonicClock
import com.spincyclecast.hub.telemetry.RealTelemetrySource
import com.spincyclecast.hub.telemetry.ReplayTelemetrySource
import com.spincyclecast.hub.telemetry.SimulatedRide
import com.spincyclecast.hub.telemetry.SimulatedTelemetrySource
import com.spincyclecast.hub.telemetry.TelemetrySource
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Clock
import java.time.Instant

/** A recorded ride the replay source can play, as debug settings lists it. */
data class ReplayRide(
    val rideId: Long,
    val startedAt: Instant,
    val mode: RideMode,
    val secondsRidden: Int,
)

/** What debug settings shows: the chosen source, the real rides to replay, and whether it is busy. */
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
    private val clock: MonotonicClock,
    private val wallClock: Clock,
    private val scope: CoroutineScope,
    private val realSource: () -> TelemetrySource = { RealTelemetrySource() },
    /** Database files and whole-history queries run off the main thread; tests pass their dispatcher. */
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val simulatedRide: SimulatedRide = DemoRide,
    private val alerter: RideAlerter = NoRideAlerter,
) {
    private val _rideHub = MutableStateFlow<RideHub?>(null)

    /** The Ride Hub for the chosen source; null until the saved choice has loaded. */
    val rideHub: StateFlow<RideHub?> = _rideHub.asStateFlow()

    private val _debug = MutableStateFlow(DebugState())

    val debug: StateFlow<DebugState> = _debug.asStateFlow()

    private var active: RideHubDatabase? = null
    private val changing = Mutex()

    init {
        scope.launch {
            changing.withLock { open(settings.telemetrySource.first(), persist = false) }
        }
    }

    /** Moves the app onto [choice]'s database and Telemetry Source, and remembers the choice. */
    suspend fun choose(choice: TelemetrySourceChoice) = changing.withLock {
        checkIdle()
        _debug.value = _debug.value.copy(busy = true)
        try {
            open(choice, persist = true)
        } finally {
            _debug.value = _debug.value.copy(busy = false)
        }
    }

    /** Throws the Sandbox away and re-seeds it from the real history. */
    suspend fun resetSandbox() = changing.withLock {
        checkIdle()
        _debug.value = _debug.value.copy(busy = true)
        try {
            withContext(ioDispatcher) { databases.resetSandbox() }
            if (_debug.value.choice.usesSandbox()) open(_debug.value.choice, persist = false)
        } finally {
            _debug.value = _debug.value.copy(busy = false)
        }
    }

    /** Rebuilds every ride's summary on the database in use; returns how many rides it rebuilt. */
    suspend fun recomputeAllSummaries(): Int = changing.withLock {
        checkIdle()
        _debug.value = _debug.value.copy(busy = true)
        try {
            withContext(ioDispatcher) { active?.rides()?.let { recomputeSummaries(it) } ?: 0 }
        } finally {
            _debug.value = _debug.value.copy(busy = false)
        }
    }

    /** Closes both database files; they reopen on the next use. */
    fun close() = databases.close()

    private suspend fun open(requested: TelemetrySourceChoice, persist: Boolean) {
        val choice = usable(requested)
        val database = when (choice) {
            TelemetrySourceChoice.Real -> databases.real()
            TelemetrySourceChoice.Simulated, is TelemetrySourceChoice.Replay -> sandbox()
        }
        active = database
        _rideHub.value = RideHub(newTelemetrySource(choice), clock, wallClock, database.rides(), scope, alerter)
        _debug.value = DebugState(choice = choice, replayRides = replayRides())
        if (persist) settings.setTelemetrySource(choice)
    }

    /** The Sandbox, seeded from the real history the first time it is needed. */
    private suspend fun sandbox(): RideHubDatabase {
        if (!databases.sandboxExists()) withContext(ioDispatcher) { databases.resetSandbox() }
        return databases.sandbox()
    }

    private fun newTelemetrySource(choice: TelemetrySourceChoice): () -> TelemetrySource = when (choice) {
        TelemetrySourceChoice.Real -> realSource
        TelemetrySourceChoice.Simulated -> ({ SimulatedTelemetrySource(simulatedRide, clock) })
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
    private suspend fun usable(choice: TelemetrySourceChoice): TelemetrySourceChoice {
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

    private fun TelemetrySourceChoice.usesSandbox(): Boolean = this != TelemetrySourceChoice.Real
}
