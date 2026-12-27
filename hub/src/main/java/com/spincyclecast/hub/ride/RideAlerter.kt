package com.spincyclecast.hub.ride

import com.spincyclecast.hub.telemetry.TelemetryDevice

/** Gets the rider's attention about their ride. */
interface RideAlerter {
    /** Called once each time [devices] have just gone Signal Lost. */
    fun signalLost(devices: Set<TelemetryDevice>)

    /** Called once when a ride has ended itself at its Planned Length. */
    fun plannedLengthReached()
}

/** For rides that need no alerts, such as tests. */
object NoRideAlerter : RideAlerter {
    override fun signalLost(devices: Set<TelemetryDevice>) = Unit

    override fun plannedLengthReached() = Unit
}
