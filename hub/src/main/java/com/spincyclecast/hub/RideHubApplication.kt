package com.spincyclecast.hub

import android.app.Application
import com.spincyclecast.hub.storage.RideHubDatabase
import com.spincyclecast.hub.telemetry.DemoRide
import com.spincyclecast.hub.telemetry.SimulatedTelemetrySource
import com.spincyclecast.hub.telemetry.SystemMonotonicClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import java.time.Clock

class RideHubApplication : Application() {

    private val appScope: CoroutineScope = MainScope()

    /**
     * The only Telemetry Source so far is simulated, so the app records into the
     * Sandbox (ADR 0003) until the real bike and strap arrive.
     */
    val rideHub: RideHub by lazy {
        val database = RideHubDatabase.open(this, RideHubDatabase.SANDBOX_FILE)
        RideHub(
            newTelemetrySource = { SimulatedTelemetrySource(DemoRide, SystemMonotonicClock) },
            clock = SystemMonotonicClock,
            wallClock = Clock.systemDefaultZone(),
            rides = database.rides(),
            scope = appScope,
            alerter = AndroidRideAlerter(this),
        )
    }
}
