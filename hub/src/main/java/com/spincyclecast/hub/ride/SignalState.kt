package com.spincyclecast.hub.ride

/**
 * What the Ride Screen says about the bike and HR Strap signals. A device is
 * lost when it has sent nothing fresh for about 3 s, or has disconnected.
 */
data class SignalState(
    val bikeLost: Boolean = false,
    val hrStrapLost: Boolean = false,
    /** Seconds until the bike's Signal Lost auto-pauses the ride; null unless counting down. */
    val bikeAutoPauseInSeconds: Int? = null,
    /** True while the ride is paused because the bike's signal was lost. */
    val autoPaused: Boolean = false,
    /** True briefly after a source comes back, so the bar can say "Bike back". */
    val bikeBack: Boolean = false,
    val hrStrapBack: Boolean = false,
) {
    val isLost: Boolean get() = bikeLost || hrStrapLost
}
