package com.spincyclecast.hub.telemetry

import com.spincyclecast.hub.storage.Sample
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlin.time.Duration.Companion.milliseconds

/**
 * Replays a recorded ride from its Samples (ADR 0002): one bike reading and one
 * HR reading per recorded second, each keeping the fields the Sample had empty.
 * The readings land in the middle of each second, so the Ride Recorder writes
 * each Sample with its own second's numbers.
 *
 * The source ride is read when the flow is collected, so a replay always reads
 * the latest state of the real database, and only through [samples] (read-only).
 */
class ReplayTelemetrySource(
    private val samples: suspend () -> List<Sample>,
    private val clock: MonotonicClock,
) : TelemetrySource {

    override val events: Flow<TelemetryEvent> = flow {
        val recorded = samples()
        val usesBike = recorded.any { it.watts != null || it.cadenceRpm != null || it.resistance != null }
        val usesStrap = recorded.any { it.heartRateBpm != null }

        if (usesBike) emit(ConnectionChange(clock.now(), TelemetryDevice.Bike, ConnectionState.Connected))
        if (usesStrap) emit(ConnectionChange(clock.now(), TelemetryDevice.HrStrap, ConnectionState.Connected))

        for (sample in recorded) {
            delay(HALF_SECOND)
            val now = clock.now()
            if (usesBike) emit(BikeReading(now, sample.watts, sample.cadenceRpm, sample.resistance))
            if (usesStrap) emit(HrReading(now, sample.heartRateBpm))
            delay(HALF_SECOND)
        }

        if (usesBike) emit(ConnectionChange(clock.now(), TelemetryDevice.Bike, ConnectionState.Disconnected))
        if (usesStrap) emit(ConnectionChange(clock.now(), TelemetryDevice.HrStrap, ConnectionState.Disconnected))
    }

    private companion object {
        val HALF_SECOND = 500.milliseconds
    }
}
