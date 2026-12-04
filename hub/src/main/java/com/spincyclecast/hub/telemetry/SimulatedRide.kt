package com.spincyclecast.hub.telemetry

import kotlin.time.Duration

/**
 * A scripted ride for the simulated Telemetry Source: consecutive segments,
 * each holding steady numbers for its length.
 */
data class SimulatedRide(val segments: List<Segment>) {

    data class Segment(
        val length: Duration,
        /** Null scripts a bike Signal Lost: no bike readings while the strap carries on. */
        val watts: Int?,
        val cadenceRpm: Double,
        val resistance: Int,
        /** Null when the rider is riding without the HR Strap, or the strap has gone Signal Lost. */
        val heartRateBpm: Int?,
    )

    class Builder {
        private val segments = mutableListOf<Segment>()

        fun segment(length: Duration, watts: Int?, cadenceRpm: Double, resistance: Int, heartRateBpm: Int? = null) {
            segments += Segment(length, watts, cadenceRpm, resistance, heartRateBpm)
        }

        fun build() = SimulatedRide(segments.toList())
    }
}

fun simulatedRide(script: SimulatedRide.Builder.() -> Unit): SimulatedRide =
    SimulatedRide.Builder().apply(script).build()
