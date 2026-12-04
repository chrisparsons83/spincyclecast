package com.spincyclecast.hub

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.StateFlow

/**
 * The screens' view of the [RideHub]. Starting a ride goes through
 * [startRideService], since the ride service owns the ride.
 */
class RideHubViewModel(
    private val rideHub: RideHub,
    private val startRideService: () -> Unit,
) : ViewModel() {
    val state: StateFlow<RideHubState> = rideHub.state

    fun startFreeRide() = startRideService()

    fun endRide() = rideHub.endRide()

    fun done() = rideHub.done()
}
