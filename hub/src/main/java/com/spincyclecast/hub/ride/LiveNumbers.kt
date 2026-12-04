package com.spincyclecast.hub.ride

import com.spincyclecast.hub.telemetry.ConnectionState

/** The live numbers the Ride Hub shows; null where there is nothing to show. */
data class LiveNumbers(
    val watts: Int? = null,
    val cadenceRpm: Double? = null,
    val resistance: Int? = null,
    val heartRateBpm: Int? = null,
    val bike: ConnectionState = ConnectionState.Disconnected,
    val hrStrap: ConnectionState = ConnectionState.Disconnected,
)
