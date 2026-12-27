package com.spincyclecast.hub.ride

import com.spincyclecast.hub.telemetry.TelemetryDevice

/** Keeps the alerts asked for; with [failing], the Planned Length alert throws once counted. */
class FakeAlerter(private val failing: Boolean = false) : RideAlerter {
    val signalLosses = mutableListOf<Set<TelemetryDevice>>()
    var plannedLengthAlerts = 0
        private set

    override fun signalLost(devices: Set<TelemetryDevice>) {
        signalLosses += devices
    }

    override fun plannedLengthReached() {
        plannedLengthAlerts++
        if (failing) error("no vibrator")
    }
}
