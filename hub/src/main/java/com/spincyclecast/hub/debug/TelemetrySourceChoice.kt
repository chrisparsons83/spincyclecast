package com.spincyclecast.hub.debug

/**
 * The Telemetry Source chosen in debug settings (ADR 0002). Real rides use the
 * real database; simulated and replayed rides run on the Sandbox (ADR 0003).
 */
sealed interface TelemetrySourceChoice {
    data object Real : TelemetrySourceChoice

    data object Simulated : TelemetrySourceChoice

    /** A replayed ride, named by its id in the real database. */
    data class Replay(val rideId: Long) : TelemetrySourceChoice
}
