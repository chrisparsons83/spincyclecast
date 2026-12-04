package com.spincyclecast.hub

import com.spincyclecast.hub.ride.NoRideAlerter
import com.spincyclecast.hub.ride.RideAlerter
import com.spincyclecast.hub.ride.RideInProgress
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
    data class Riding(val ride: RideInProgress) : RideHubState
    data class Ended(val rideId: Long, val summary: RideSummary) : RideHubState {
        /** A false start: the rider is offered discard rather than keeping it in history. */
        val offersDiscard: Boolean get() = summary.secondsRidden < SHORT_RIDE_SECONDS
    }
}

/** A ride shorter than this is offered for discard when it ends. */
private const val SHORT_RIDE_SECONDS = 5 * 60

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
    private val alerter: RideAlerter = NoRideAlerter,
) {
    private val _state = MutableStateFlow<RideHubState>(RideHubState.Start)
    val state: StateFlow<RideHubState> = _state.asStateFlow()

    private val changing = Mutex()

    /** Starts a Free Ride recording in [recordingScope], unless a ride is already under way. */
    suspend fun startFreeRide(recordingScope: CoroutineScope) = changing.withLock {
        if (_state.value != RideHubState.Start) return@withLock
        val ride = RideInProgress.startFreeRide(newTelemetrySource(), clock, wallClock, rides, recordingScope, alerter)
        _state.value = RideHubState.Riding(ride)
    }

    /** Stops the ride clock and the Samples; a no-op unless a ride is under way. */
    fun pause() = withRide { it.pause() }

    /** Restarts the ride clock where it stopped; a no-op unless a ride is under way. */
    fun resume() = withRide { it.resume() }

    fun endRide() = withRide { ride ->
        _state.value = RideHubState.Ended(ride.rideId, ride.end())
    }

    /** Deletes a ride along with its Samples and pauses, returning to the start if it was the ride shown. */
    fun deleteRide(rideId: Long) = locked {
        rides.delete(rideId)
        val state = _state.value
        if (state is RideHubState.Ended && state.rideId == rideId) _state.value = RideHubState.Start
    }

    /** Back to the start, ready for the next ride. */
    fun done() {
        _state.value.let { if (it is RideHubState.Ended) _state.compareAndSet(it, RideHubState.Start) }
    }

    /** Runs [action] on the ride under way, if there is one. */
    private fun withRide(action: suspend (RideInProgress) -> Unit) = locked {
        val riding = _state.value as? RideHubState.Riding ?: return@locked
        action(riding.ride)
    }

    /** Runs [change] in [scope], one state change at a time. */
    private fun locked(change: suspend () -> Unit) {
        scope.launch { changing.withLock { change() } }
    }
}
