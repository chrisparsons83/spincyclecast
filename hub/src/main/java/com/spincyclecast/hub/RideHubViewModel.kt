package com.spincyclecast.hub

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.spincyclecast.hub.ride.RidePlan
import com.spincyclecast.hub.workout.ShapeRotation
import com.spincyclecast.hub.workout.SteadyWattsOfferAnswer
import com.spincyclecast.hub.workout.WeeklyPlan
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn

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
    private val startRideService: (RidePlan) -> Unit,
    private val resumeRideService: (Long) -> Unit,
) : ViewModel() {

    /** Null while the chosen Telemetry Source and database are still being opened. */
    val state: StateFlow<RideHubState?> = rideHub
        .flatMapLatest { current -> current?.state ?: flowOf(null) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, rideHub.value?.state?.value)

    /**
     * Where each family's shape rotation stands, for the wizard: worked out
     * from history again whenever the Ride Hub is back at the start, so a ride
     * just saved moves it on. Null until first worked out.
     */
    val shapeRotation: StateFlow<ShapeRotation?> = rideHub
        .flatMapLatest { current ->
            current?.state?.filter { it == RideHubState.Start }?.mapLatest { current.shapeRotation() } ?: flowOf(null)
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /**
     * The rider's week against the Weekly Plan, for the wizard's suggested
     * family and Start Prompt; worked out from history whenever the Ride Hub is
     * back at the start, so a ride just saved moves it on. Null until worked
     * out, and again once the Ride Hub leaves the start: the wizard preselects
     * the suggested family when it opens, so it must never open on the plan
     * from before the last ride.
     */
    val weeklyPlan: StateFlow<WeeklyPlan?> = rideHub
        .flatMapLatest { current ->
            current?.state?.mapLatest { if (it == RideHubState.Start) current.weeklyPlan() else null } ?: flowOf(null)
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Starts [plan] in the foreground service, so recording survives app switches. */
    fun startRide(plan: RidePlan) = startRideService(plan)

    /** Picks the interrupted ride back up in the foreground service, so recording survives app switches. */
    fun resumeRide(rideId: Long) = resumeRideService(rideId)

    /** Ends the interrupted ride the resume dialog offered, keeping it with its summary. */
    fun endIncompleteRide(rideId: Long) = rideHub.value?.endIncompleteRide(rideId)

    /** Discards the interrupted ride the resume dialog offered, with its Samples and pauses. */
    fun discardIncompleteRide(rideId: Long) = rideHub.value?.deleteRide(rideId)

    fun pause() = rideHub.value?.pause()

    fun resume() = rideHub.value?.resume()

    fun endRide() = rideHub.value?.endRide()

    /** Discards or deletes a ride, along with its Samples and pauses. */
    fun deleteRide(rideId: Long) = rideHub.value?.deleteRide(rideId)

    /** Accepts or declines the Steady Watts offer on the summary showing. */
    fun answerSteadyWattsOffer(answer: SteadyWattsOfferAnswer) = rideHub.value?.answerSteadyWattsOffer(answer)

    fun done() = rideHub.value?.done()
}
