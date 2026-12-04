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
    private val resumeRideService: (Long) -> Unit,
) : ViewModel() {
    val state: StateFlow<RideHubState> = rideHub.state

    fun startFreeRide() = startRideService()

    /** Picks the interrupted ride back up in the foreground service, so recording survives app switches. */
    fun resumeRide(rideId: Long) = resumeRideService(rideId)

    /** Ends the interrupted ride the resume dialog offered, keeping it with its summary. */
    fun endIncompleteRide(rideId: Long) = rideHub.endIncompleteRide(rideId)

    /** Discards the interrupted ride the resume dialog offered, with its Samples and pauses. */
    fun discardIncompleteRide(rideId: Long) = rideHub.discardIncompleteRide(rideId)

    fun pause() = rideHub.pause()

    fun resume() = rideHub.resume()

    fun endRide() = rideHub.endRide()

    /** Discards or deletes a ride, along with its Samples and pauses. */
    fun deleteRide(rideId: Long) = rideHub.deleteRide(rideId)

    fun done() = rideHub.done()
}
