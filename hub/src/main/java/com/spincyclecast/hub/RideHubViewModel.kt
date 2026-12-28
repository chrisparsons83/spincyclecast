package com.spincyclecast.hub

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.spincyclecast.hub.history.History
import com.spincyclecast.hub.history.RideDetail
import com.spincyclecast.hub.queue.QueuedVideo
import com.spincyclecast.hub.ride.RidePlan
import com.spincyclecast.hub.workout.ShapeRotation
import com.spincyclecast.hub.workout.SteadyWattsOfferAnswer
import com.spincyclecast.hub.workout.WeeklyPlan
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * The screens' view of the [RideHub]. Starting a ride goes through
 * [startRideService], since the ride service owns the ride.
 *
 * The Ride Hub is replaced when debug settings change the Telemetry Source and
 * database, so the screens follow whichever one is current; null means the
 * saved choice is still loading.
 */
class RideHubViewModel(
    private val rideHub: StateFlow<RideHub?>,
    private val startRideService: (RidePlan, List<QueuedVideo>) -> Unit,
    private val resumeRideService: (Long) -> Unit,
    /** The Ride Queue built for the next ride. */
    private val queue: () -> List<QueuedVideo> = { emptyList() },
    /** Empties the Ride Queue, once the ride it was built for has started. */
    private val clearQueue: () -> Unit = {},
) : ViewModel() {

    /**
     * Whether a ride was asked to start with the Ride Queue. The service may
     * refuse it (a resume offer, no Steady Watts), so the queue is only emptied
     * once the ride is under way and kept when it never begins.
     */
    private var queueHandedOver = false

    /** Null while the chosen Telemetry Source and database are still being opened. */
    val state: StateFlow<RideHubState?> = rideHub
        .flatMapLatest { current -> current?.state ?: flowOf(null) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, rideHub.value?.state?.value)

    init {
        viewModelScope.launch {
            state.collect { current ->
                when (current) {
                    is RideHubState.Riding -> if (queueHandedOver) clearQueue()
                    // A resumed ride never takes the queue.
                    is RideHubState.ResumeOffer -> Unit
                    else -> return@collect
                }
                queueHandedOver = false
            }
        }
    }

    /** Where each family's shape rotation stands, for the wizard; see [workedOutAtStart]. */
    val shapeRotation: StateFlow<ShapeRotation?> = workedOutAtStart(RideHub::shapeRotation)

    /**
     * The rider's week against the Weekly Plan, for the wizard's suggested
     * family and Start Prompt; see [workedOutAtStart].
     */
    val weeklyPlan: StateFlow<WeeklyPlan?> = workedOutAtStart(RideHub::weeklyPlan)

    private val _history = MutableStateFlow<History?>(null)

    /** The History page as last worked out by [loadHistory]; null until then. */
    val history: StateFlow<History?> = _history.asStateFlow()

    private val _openedRide = MutableStateFlow<RideDetail?>(null)

    /** The finished ride opened from History, as its detail screen shows it; null when none is open. */
    val openedRide: StateFlow<RideDetail?> = _openedRide.asStateFlow()

    /** Works History out afresh from the current Ride Hub's history, as History opens. */
    fun loadHistory() {
        // Never show a History from before the last ride or deletion while it is worked out.
        _history.value = null
        viewModelScope.launch { _history.value = rideHub.value?.history() }
    }

    /** Opens a finished ride from History. */
    fun openRide(rideId: Long) {
        viewModelScope.launch { _openedRide.value = rideHub.value?.rideDetail(rideId) }
    }

    /** Back from the ride opened from History. */
    fun closeRide() {
        _openedRide.value = null
    }

    /** Deletes the ride opened from History, with its Samples and pauses, and works History out again without it. */
    fun deleteOpenedRide() {
        val ride = _openedRide.value ?: return
        viewModelScope.launch {
            val current = rideHub.value ?: return@launch
            current.deleteSavedRide(ride.rideId)
            _openedRide.value = null
            _history.value = current.history()
        }
    }

    /**
     * Starts [plan] in the foreground service, so recording survives app
     * switches, with the Ride Queue built for it; every ride starts the next
     * one's queue empty.
     */
    fun startRide(plan: RidePlan) {
        queueHandedOver = true
        startRideService(plan, queue())
    }

    /** Picks the interrupted ride back up in the foreground service, so recording survives app switches. */
    fun resumeRide(rideId: Long) = resumeRideService(rideId)

    /** Ends the interrupted ride the resume dialog offered, keeping it with its summary. */
    fun endIncompleteRide(rideId: Long) = rideHub.value?.endIncompleteRide(rideId)

    /** Discards the interrupted ride the resume dialog offered, with its Samples and pauses. */
    fun discardIncompleteRide(rideId: Long) = rideHub.value?.deleteRide(rideId)

    fun pause() = rideHub.value?.pause()

    fun resume() = rideHub.value?.resume()

    fun endRide() = rideHub.value?.endRide()

    /** Writes the ride's Ride Queue to YouTube again after it failed. */
    fun retryPlaylist() = rideHub.value?.retryPlaylist()

    /** Discards or deletes a ride, along with its Samples and pauses. */
    fun deleteRide(rideId: Long) = rideHub.value?.deleteRide(rideId)

    /** Accepts or declines the Steady Watts offer on the summary showing. */
    fun answerSteadyWattsOffer(answer: SteadyWattsOfferAnswer) = rideHub.value?.answerSteadyWattsOffer(answer)

    fun done() = rideHub.value?.done()

    /**
     * [workOut] from history whenever the current Ride Hub is back at the
     * start, so a ride just saved moves it on. Null until worked out, and again
     * once the Ride Hub leaves the start: the wizard reads these when it opens,
     * so it must never open on a value from before the last ride.
     */
    private fun <T : Any> workedOutAtStart(workOut: suspend RideHub.() -> T): StateFlow<T?> = rideHub
        .flatMapLatest { current ->
            current?.state?.mapLatest { if (it == RideHubState.Start) current.workOut() else null } ?: flowOf(null)
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
}
