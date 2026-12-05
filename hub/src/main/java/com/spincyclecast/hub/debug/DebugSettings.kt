package com.spincyclecast.hub.debug

import kotlinx.coroutines.flow.Flow

/** The debug-only choices that survive app restarts. */
interface DebugSettings {
    /**
     * The Telemetry Source last chosen. Until one is chosen this is the
     * simulated ride on the Sandbox, the app's only working source until the
     * real bike and HR Strap land.
     */
    val telemetrySource: Flow<TelemetrySourceChoice>

    suspend fun setTelemetrySource(choice: TelemetrySourceChoice)
}
