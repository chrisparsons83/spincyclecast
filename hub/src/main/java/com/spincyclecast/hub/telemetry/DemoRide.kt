package com.spincyclecast.hub.telemetry

import kotlin.time.Duration.Companion.minutes

/** The simulated ride the Ride Hub plays until real Telemetry Sources can be chosen. */
val DemoRide: SimulatedRide = simulatedRide {
    segment(3.minutes, watts = 85, cadenceRpm = 78.0, resistance = 18, heartRateBpm = 102)
    segment(3.minutes, watts = 100, cadenceRpm = 82.0, resistance = 22, heartRateBpm = 110)
    segment(2.minutes, watts = 120, cadenceRpm = 86.0, resistance = 26, heartRateBpm = 117)
    repeat(4) {
        segment(5.minutes, watts = 135, cadenceRpm = 88.5, resistance = 30, heartRateBpm = 124)
        segment(1.minutes, watts = 150, cadenceRpm = 92.0, resistance = 33, heartRateBpm = 128)
    }
    segment(5.minutes, watts = 85, cadenceRpm = 80.0, resistance = 18, heartRateBpm = 112)
}
