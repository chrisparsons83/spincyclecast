package com.spincyclecast.hub.telemetry

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * The real bike and HR Strap. The bike's readings come from FTMS Indoor Bike
 * Data over [bike], and heart rate from Heart Rate Measurement over [strap];
 * both stay connected while the ride collects. A ride needs the bike but not
 * the strap: a strap that isn't connected stays Disconnected and sends no
 * heart rate, and the ride carries on with it empty.
 */
class RealTelemetrySource(
    private val bike: BikeConnection,
    private val strap: StrapConnection,
    private val clock: MonotonicClock,
) : TelemetrySource {

    override val events: Flow<TelemetryEvent> = channelFlow {
        launch { bike.keepConnected() }
        launch { bike.readings.collect { send(it) } }
        launch { strap.keepConnected() }
        launch { strap.readings.collect { send(it) } }
        launch {
            strap.status.map { it.isConnected }.connectionChanges(TelemetryDevice.HrStrap).collect { send(it) }
        }
        bike.status.map { it.readyToRide }.connectionChanges(TelemetryDevice.Bike).collect { send(it) }
    }

    private fun Flow<Boolean>.connectionChanges(device: TelemetryDevice): Flow<ConnectionChange> = this
        .map { if (it) ConnectionState.Connected else ConnectionState.Disconnected }
        .distinctUntilChanged()
        // Every device starts out Disconnected, so only a change from there is news.
        .dropWhile { it == ConnectionState.Disconnected }
        .map { ConnectionChange(clock.now(), device, it) }

    /** A ride on the real source needs the bike connected to start. */
    override fun readyToStart(): Boolean = bike.status.value.readyToRide
}
