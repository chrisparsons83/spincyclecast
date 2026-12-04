package com.spincyclecast.hub.telemetry

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/**
 * The real bike and HR Strap. Their BLE halves arrive in the FTMS and HR Strap
 * tickets; until then both devices start out Disconnected and stay that way, so
 * the app can still choose the real Telemetry Source and record into real
 * history.
 */
class RealTelemetrySource : TelemetrySource {
    override val events: Flow<TelemetryEvent> = emptyFlow()
}
