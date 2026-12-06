package com.spincyclecast.hub

import android.content.res.Resources
import com.spincyclecast.hub.ride.SignalState

/**
 * What the Signal Lost bar says, the loudest problem first; null when every
 * signal is fine. The Ride Screen shows it, and the Overlay Frame carries it
 * to the TV, so both say the same thing.
 */
fun signalBannerText(signal: SignalState, resources: Resources): String? = when {
    signal.bikeLost && signal.hrStrapLost && signal.autoPaused -> resources.getString(R.string.signal_lost_both_paused)
    signal.bikeLost && signal.hrStrapLost && signal.bikeAutoPauseInSeconds != null ->
        resources.getString(R.string.signal_lost_both_pausing, signal.bikeAutoPauseInSeconds)
    signal.bikeLost && signal.hrStrapLost -> resources.getString(R.string.signal_lost_both)
    signal.bikeLost && signal.autoPaused -> resources.getString(R.string.signal_lost_bike_paused)
    signal.bikeLost -> signal.bikeAutoPauseInSeconds?.let { resources.getString(R.string.signal_lost_bike_pausing, it) }
        ?: resources.getString(R.string.signal_lost_bike)
    signal.hrStrapLost -> resources.getString(R.string.signal_lost_hr)
    signal.bikeBack && signal.hrStrapBack -> resources.getString(R.string.both_back)
    signal.bikeBack -> resources.getString(R.string.bike_back)
    signal.hrStrapBack -> resources.getString(R.string.hr_strap_back)
    else -> null
}
