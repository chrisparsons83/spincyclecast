package com.spincyclecast.hub

import com.spincyclecast.hub.ride.NoRideAlerter
import com.spincyclecast.hub.ride.ResumableRide
import com.spincyclecast.hub.ride.RideAlerter
import com.spincyclecast.hub.ride.RideInProgress
import com.spincyclecast.hub.ride.RideSummary
import com.spincyclecast.hub.ride.resumableRide
import com.spincyclecast.hub.ride.rideSummary
import com.spincyclecast.hub.storage.RideDao
import com.spincyclecast.hub.storage.RideStatus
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

/** Where the Ride Hub is: before a ride, offering an interrupted one, riding, or looking at the summary of the ride just ended. */
sealed interface RideHubState {
    data object Start : RideHubState

    /** A ride was cut short by the app dying; the rider decides what happens to it. */
    data class ResumeOffer(val ride: ResumableRide) : RideHubState

    data class Riding(val ride: RideInProgress) : RideHubState

    data class Ended(
        val rideId: Long,
        val summary: RideSummary,
        /** A false start is offered for discard; a ride the rider chose to save is not. */
        val offersDiscard: Boolean = summary.secondsRidden < SHORT_RIDE_SECONDS,
    ) : RideHubState
}

/** A ride shorter than this is offered for discard when it ends. */
private const val SHORT_RIDE_SECONDS = 5 * 60

/**
 * Runs one ride at a time for the whole app, so the ride outlives the screens.
 * The ride service starts the ride and keeps it recording; ending it saves the
 * summary in [scope], so leaving the app mid-save loses nothing. A ride left
 * Incomplete when the app launches was cut short by the app dying, so it is
 * kept and offered back rather than thrown away.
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

    init {
        // A ride's row is written when it starts, so one still Incomplete when
        // the app launches was cut short by the app dying: offer it back.
        scope.launch { changing.withLock { offerInterruptedRide() } }
    }

    /** Starts a Free Ride recording in [recordingScope], unless a ride is already under way. */
    suspend fun startFreeRide(recordingScope: CoroutineScope) = changing.withLock {
        if (_state.value != RideHubState.Start) return@withLock
        if (offerInterruptedRide()) return@withLock
        val ride = RideInProgress.startFreeRide(newTelemetrySource(), clock, wallClock, rides, recordingScope, alerter)
        _state.value = RideHubState.Riding(ride)
    }

    /**
     * Picks up an interrupted ride in [recordingScope]; a no-op unless the
     * ride is still Incomplete and nothing else is under way.
     */
    suspend fun resumeRide(rideId: Long, recordingScope: CoroutineScope) = changing.withLock {
        if (_state.value is RideHubState.Riding) return@withLock
        val ride = rides.ride(rideId) ?: return@withLock
        if (ride.status != RideStatus.Incomplete) return@withLock
        val resumed = RideInProgress.resume(rideId, newTelemetrySource(), clock, wallClock, rides, recordingScope, alerter)
        _state.value = RideHubState.Riding(resumed)
    }

    /** Stops the ride clock and the Samples; a no-op unless a ride is under way. */
    fun pause() = withRide { it.pause() }

    /** Restarts the ride clock where it stopped; a no-op unless a ride is under way. */
    fun resume() = withRide { it.resume() }

    fun endRide() = withRide { ride ->
        _state.value = RideHubState.Ended(ride.rideId, ride.end())
    }

    /**
     * Finalises an interrupted ride with its summary, as the ride's End & save
     * choice. The rider chose to keep it, so it is not offered for discard; a
     * pause still open when the app died is closed now.
     */
    fun endIncompleteRide(rideId: Long) = locked {
        val ride = rides.ride(rideId) ?: return@locked
        if (ride.status != RideStatus.Incomplete) return@locked
        rides.pauses(rideId).firstOrNull { it.endedAt == null }?.let { open ->
            rides.update(open.copy(endedAt = wallClock.instant()))
        }
        val summary = rideSummary(rides.samples(rideId))
        rides.update(ride.copy(status = RideStatus.Complete, actualLengthSeconds = summary.secondsRidden, summary = summary))
        _state.value = RideHubState.Ended(rideId, summary, offersDiscard = false)
    }

    /** Discards an interrupted ride with its Samples and pauses, back to the start. */
    fun discardIncompleteRide(rideId: Long) = deleteRide(rideId)

    /** Deletes a ride along with its Samples and pauses, returning to the start if it was the ride shown. */
    fun deleteRide(rideId: Long) = locked {
        rides.delete(rideId)
        when (val state = _state.value) {
            is RideHubState.Ended -> if (state.rideId == rideId) _state.value = RideHubState.Start
            is RideHubState.ResumeOffer -> if (state.ride.rideId == rideId) _state.value = RideHubState.Start
            else -> Unit
        }
    }

    /** Back to the start, ready for the next ride. */
    fun done() {
        _state.value.let { if (it is RideHubState.Ended) _state.compareAndSet(it, RideHubState.Start) }
    }

    /**
     * Offers an unfinished ride back, if there is one and nothing is under way;
     * true when the rider now has a choice to make.
     */
    private suspend fun offerInterruptedRide(): Boolean {
        if (_state.value != RideHubState.Start) return false
        val ride = rides.ridesWithStatus(RideStatus.Incomplete).firstOrNull() ?: return false
        val offer = resumableRide(ride, rides.sampleCount(ride.id), rides.pauses(ride.id))
        _state.value = RideHubState.ResumeOffer(offer)
        return true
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
