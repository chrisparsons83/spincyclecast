package com.spincyclecast.hub

import android.app.Application
import android.telephony.TelephonyManager
import coil3.PlatformContext
import coil3.SingletonImageLoader
import com.spincyclecast.hub.debug.DataStoreDebugSettings
import com.spincyclecast.hub.debug.RideHubEnvironment
import com.spincyclecast.hub.queue.RidePlaylists
import com.spincyclecast.hub.settings.DataStoreRiderSettings
import com.spincyclecast.hub.settings.RiderSettings
import com.spincyclecast.hub.storage.RideDatabases
import com.spincyclecast.hub.telemetry.AndroidBikeRadio
import com.spincyclecast.hub.telemetry.AndroidStrapRadio
import com.spincyclecast.hub.telemetry.BikeConnection
import com.spincyclecast.hub.telemetry.StrapConnection
import com.spincyclecast.hub.telemetry.SystemMonotonicClock
import com.spincyclecast.hub.tv.NsdTvFinder
import com.spincyclecast.hub.tv.TvLink
import com.spincyclecast.hub.youtube.YouTubeAccount
import com.spincyclecast.hub.youtube.YouTubeGateway
import com.spincyclecast.hub.youtube.gateway
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import java.time.Clock
import java.util.Locale

class RideHubApplication :
    Application(),
    SingletonImageLoader.Factory {

    private val appScope: CoroutineScope = MainScope()

    /** The one image loader, which Coil asks for when the first thumbnail is shown. */
    override fun newImageLoader(context: PlatformContext) = thumbnailLoader(context)

    /** The rider's settings: Endurance HR band and default ride lengths. */
    val riderSettings: RiderSettings by lazy { DataStoreRiderSettings.forContext(this) }

    /** The rider's YouTube sign-in, which the real YouTube gateway calls the Data API with. */
    val youTubeAccount: YouTubeAccount by lazy { YouTubeAccount(this) }

    /** The Ride Hub's only door to the YouTube Data API. */
    val youTube: YouTubeGateway by lazy { youTubeAccount.gateway() }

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
            bike = BikeConnection(AndroidBikeRadio(this), riderSettings, SystemMonotonicClock, appScope),
            strap = StrapConnection(AndroidStrapRadio(this), riderSettings, SystemMonotonicClock, appScope),
            alerter = AndroidRideAlerter(this),
            ridePlaylists = RidePlaylists(youTube, riderCountry()),
        )
    }

    /** The link to the TV Companion; the ride service has it send each ride to the TV, and the Ride Screen places the overlay through it. */
    val tvLink: TvLink by lazy {
        TvLink(
            NsdTvFinder(this),
            riderSettings,
            stepName = { getString(stepNameRes(it)) },
            signalBanner = { signalBannerText(it, resources) },
        )
    }

    /**
     * Where YouTube most likely thinks the rider is, for hiding region-blocked
     * videos: the mobile network's country, else the SIM's, else the phone's
     * locale; null when none says.
     */
    fun riderCountry(): String? {
        val telephony = getSystemService(TelephonyManager::class.java)
        return listOfNotNull(telephony?.networkCountryIso, telephony?.simCountryIso, Locale.getDefault().country)
            .firstOrNull { it.isNotBlank() }
            ?.uppercase(Locale.ROOT)
    }
}
