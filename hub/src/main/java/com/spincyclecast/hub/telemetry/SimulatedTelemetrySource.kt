package com.spincyclecast.hub.telemetry

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * Plays a [SimulatedRide]: both devices connect at the start, the bike reports
 * at the FTMS rate (2 Hz) and the HR Strap once a second, and both disconnect
 * when the script ends.
 */
class SimulatedTelemetrySource(
    private val ride: SimulatedRide,
    private val clock: MonotonicClock,
) : TelemetrySource {

    override val events: Flow<TelemetryEvent> = flow {
        val usesStrap = ride.segments.any { it.heartRateBpm != null }
        emit(ConnectionChange(clock.now(), TelemetryDevice.Bike, ConnectionState.Connected))
        if (usesStrap) emit(ConnectionChange(clock.now(), TelemetryDevice.HrStrap, ConnectionState.Connected))

        var elapsed = Duration.ZERO
        // Segment ends are kept on the script's timeline, so a segment that is
        // not a whole number of bike intervals doesn't push the next one late.
        var segmentEnd = Duration.ZERO
        for (segment in ride.segments) {
            segmentEnd += segment.length
            while (elapsed < segmentEnd) {
                val now = clock.now()
                if (segment.watts != null) {
                    emit(BikeReading(now, segment.watts, segment.cadenceRpm, segment.resistance))
                }
                if (segment.heartRateBpm != null && elapsed.isWholeSecond()) emit(HrReading(now, segment.heartRateBpm))
                delay(BIKE_INTERVAL)
                elapsed += BIKE_INTERVAL
            }
        }

        emit(ConnectionChange(clock.now(), TelemetryDevice.Bike, ConnectionState.Disconnected))
        if (usesStrap) emit(ConnectionChange(clock.now(), TelemetryDevice.HrStrap, ConnectionState.Disconnected))
    }

    private fun Duration.isWholeSecond() = inWholeMilliseconds % 1.seconds.inWholeMilliseconds == 0L

    private companion object {
        val BIKE_INTERVAL = 500.milliseconds
    }
}
