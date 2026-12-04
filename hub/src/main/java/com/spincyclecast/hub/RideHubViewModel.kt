package com.spincyclecast.hub

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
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
    private val startRideService: () -> Unit,
    private val resumeRideService: (Long) -> Unit,
) : ViewModel() {

    /** Null while the chosen Telemetry Source and database are still being opened. */
    val state: StateFlow<RideHubState?> = rideHub
        .flatMapLatest { current -> current?.state ?: flowOf(null) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, rideHub.value?.state?.value)

    constructor(
        rideHub: RideHub,
        startRideService: () -> Unit,
        resumeRideService: (Long) -> Unit,
    ) : this(MutableStateFlow(rideHub), startRideService, resumeRideService)

    fun startFreeRide() = startRideService()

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

    fun done() = rideHub.value?.done()
}
