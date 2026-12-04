package com.spincyclecast.hub

import com.spincyclecast.hub.ride.RideSession
import com.spincyclecast.hub.ride.RideSummary
import com.spincyclecast.hub.storage.RideDao
import com.spincyclecast.hub.telemetry.MonotonicClock
import com.spincyclecast.hub.telemetry.TelemetrySource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock

/** Where the Ride Hub is: before a ride, riding, or looking at the summary of the ride just ended. */
sealed interface RideHubState {
    data object Start : RideHubState
    data class Riding(val session: RideSession) : RideHubState
    data class Ended(val summary: RideSummary) : RideHubState
}

/**
 * Runs one ride at a time for the whole app, so the ride outlives the screens.
 * The ride service starts the ride and keeps it recording; ending it saves the
 * summary in [scope], so leaving the app mid-save loses nothing.
 */
class RideHub(
    private val newTelemetrySource: () -> TelemetrySource,
    private val clock: MonotonicClock,
    private val wallClock: Clock,
    private val rides: RideDao,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow<RideHubState>(RideHubState.Start)
    val state: StateFlow<RideHubState> = _state.asStateFlow()

    private val changing = Mutex()

    /** Starts a Free Ride recording in [recordingScope], unless a ride is already under way. */
    suspend fun startFreeRide(recordingScope: CoroutineScope) = changing.withLock {
        if (_state.value != RideHubState.Start) return@withLock
        val session = RideSession.startFreeRide(newTelemetrySource(), clock, wallClock, rides, recordingScope)
        _state.value = RideHubState.Riding(session)
    }

    fun endRide() {
        scope.launch {
            changing.withLock {
                val riding = _state.value as? RideHubState.Riding ?: return@withLock
                _state.value = RideHubState.Ended(riding.session.end())
            }
        }
    }

    /** Back to the start, ready for the next ride. */
    fun done() {
        _state.value.let { if (it is RideHubState.Ended) _state.compareAndSet(it, RideHubState.Start) }
    }
}
