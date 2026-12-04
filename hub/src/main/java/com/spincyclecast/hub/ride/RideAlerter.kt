package com.spincyclecast.hub.ride

import com.spincyclecast.hub.telemetry.TelemetryDevice

/** Warns the rider that a Telemetry Source has gone Signal Lost. */
fun interface RideAlerter {
    /** Called once for each source that has just gone Signal Lost. */
    fun signalLost(sources: Set<TelemetryDevice>)
}

/** For rides that need no warning, such as tests. */
val NoRideAlerter = RideAlerter { }
