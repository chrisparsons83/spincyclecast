package com.spincyclecast.hub.ride

import com.spincyclecast.hub.telemetry.TelemetryDevice

/** Warns the rider that the bike or HR Strap has gone Signal Lost. */
fun interface RideAlerter {
    /** Called once each time [devices] have just gone Signal Lost. */
    fun signalLost(devices: Set<TelemetryDevice>)
}

/** For rides that need no warning, such as tests. */
val NoRideAlerter = RideAlerter { }
