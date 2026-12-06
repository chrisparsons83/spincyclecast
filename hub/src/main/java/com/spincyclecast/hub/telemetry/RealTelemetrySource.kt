package com.spincyclecast.hub.telemetry

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * The real bike and HR Strap. The bike's readings come from FTMS Indoor Bike
 * Data over [bike], which stays connected while the ride collects; the HR
 * Strap arrives in its own ticket and until then stays Disconnected.
 */
class RealTelemetrySource(
    private val bike: BikeConnection,
    private val clock: MonotonicClock,
) : TelemetrySource {

    override val events: Flow<TelemetryEvent> = channelFlow {
        launch { bike.keepConnected() }
        launch { bike.readings.collect { send(it) } }
        bike.status
            .map { if (it is BikeStatus.Connected) ConnectionState.Connected else ConnectionState.Disconnected }
            .distinctUntilChanged()
            // Every device starts out Disconnected, so only a change from there is news.
            .dropWhile { it == ConnectionState.Disconnected }
            .collect { send(ConnectionChange(clock.now(), TelemetryDevice.Bike, it)) }
    }

    /** A ride on the real source needs the bike connected to start. */
    override fun readyToStart(): Boolean = bike.status.value is BikeStatus.Connected
}
