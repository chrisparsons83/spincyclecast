package com.spincyclecast.hub

import android.app.Application
import com.spincyclecast.hub.debug.DataStoreDebugSettings
import com.spincyclecast.hub.debug.RideHubEnvironment
import com.spincyclecast.hub.settings.DataStoreRiderSettings
import com.spincyclecast.hub.settings.RiderSettings
import com.spincyclecast.hub.storage.RideDatabases
import com.spincyclecast.hub.telemetry.SystemMonotonicClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import java.time.Clock

class RideHubApplication : Application() {

    private val appScope: CoroutineScope = MainScope()

    /** The rider's settings: Endurance HR band and default ride lengths. */
    val riderSettings: RiderSettings by lazy { DataStoreRiderSettings.forContext(this) }

    /**
     * The Telemetry Source and database the app is using (ADR 0003): the real
     * bike and history, or a simulated or replayed ride on the Sandbox.
     */
    val environment: RideHubEnvironment by lazy {
        RideHubEnvironment(
            databases = RideDatabases(this),
            settings = DataStoreDebugSettings.forContext(this),
            riderSettings = riderSettings,
            clock = SystemMonotonicClock,
            wallClock = Clock.systemDefaultZone(),
            scope = appScope,
            alerter = AndroidRideAlerter(this),
        )
    }
}
