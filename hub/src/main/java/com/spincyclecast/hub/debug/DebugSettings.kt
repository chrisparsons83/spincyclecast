package com.spincyclecast.hub.debug

import kotlinx.coroutines.flow.Flow

/** The debug-only choices that survive app restarts. */
interface DebugSettings {
    /** The Telemetry Source last chosen; until one is chosen, the real bike and HR Strap. */
    val telemetrySource: Flow<TelemetrySourceChoice>

    suspend fun setTelemetrySource(choice: TelemetrySourceChoice)
}
