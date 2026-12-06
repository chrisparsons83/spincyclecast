package com.spincyclecast.hub.telemetry

import kotlinx.coroutines.flow.Flow
import kotlin.time.Duration

/**
 * Where a ride's live telemetry comes from: the bike and HR Strap, a simulated
 * ride, or a replay of a recorded ride (ADR 0002).
 */
interface TelemetrySource {
    /**
     * Bike readings, HR readings and per-device connection changes, starting
     * when collected. Every device starts out [ConnectionState.Disconnected]
     * until the source says otherwise.
     */
    val events: Flow<TelemetryEvent>

    /** Whether a ride can start on this source now; the real source needs its bike connected. */
    fun readyToStart(): Boolean = true
}

/** The devices a Telemetry Source reports on. */
enum class TelemetryDevice { Bike, HrStrap }

enum class ConnectionState { Disconnected, Connected }

sealed interface TelemetryEvent {
    /** When it happened, on the [MonotonicClock] the source was given. */
    val at: Duration
}

/**
 * One reading from the bike's FTMS Indoor Bike Data, as reported. A replayed
 * reading has a field empty where the recorded Sample had no fresh value.
 */
data class BikeReading(
    override val at: Duration,
    val watts: Int?,
    val cadenceRpm: Double?,
    /** The console's resistance number, 1–100. */
    val resistance: Int?,
) : TelemetryEvent

/** One heart-rate reading from the HR Strap; empty on a replayed second with no HR. */
data class HrReading(
    override val at: Duration,
    val bpm: Int?,
) : TelemetryEvent

data class ConnectionChange(
    override val at: Duration,
    val device: TelemetryDevice,
    val state: ConnectionState,
) : TelemetryEvent
