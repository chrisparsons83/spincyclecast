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

    fun pause() = rideHub.pause()

    fun resume() = rideHub.resume()

    fun endRide() = rideHub.endRide()

    /** Discards or deletes a ride, along with its Samples and pauses. */
    fun deleteRide(rideId: Long) = rideHub.deleteRide(rideId)

    fun done() = rideHub.done()
}
