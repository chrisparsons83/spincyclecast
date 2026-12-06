package com.spincyclecast.hub.settings

import com.spincyclecast.hub.storage.WorkoutFamily
import com.spincyclecast.shared.OverlaySide
import kotlinx.coroutines.flow.Flow

/**
 * The rider's single settings, kept outside ride history. Steady Watts is not
 * here: it is a change log in the database.
 */
interface RiderSettings {
    val enduranceHrBand: Flow<HrBand>

    /** The length the wizard starts at for each Workout Family. */
    val defaultLengths: Flow<DefaultLengths>

    /** The side the Telemetry Overlay was last docked to, where each ride starts it. */
    val lastOverlaySide: Flow<OverlaySide>

    /** The bike found on first use, connected to on every later ride; null until found or once forgotten. */
    val rememberedBike: Flow<RememberedBike?>

    /** The HR Strap found on first use, connected to on every later ride; null until found or once forgotten. */
    val rememberedStrap: Flow<RememberedStrap?>

    /** The channel whose live stream ends every Ride Queue; null when the rider has chosen none. */
    val fallbackChannel: Flow<FallbackChannel?>

    suspend fun setEnduranceHrBand(band: HrBand)

    suspend fun setDefaultLengths(lengths: DefaultLengths)

    suspend fun setLastOverlaySide(side: OverlaySide)

    /** Chooses [channel] as the one Fallback Channel; null clears it. */
    suspend fun setFallbackChannel(channel: FallbackChannel?)

    /** Remembers [device] as the bike; null forgets it, so the next connection scans afresh. */
    suspend fun setRememberedBike(device: RememberedBike?)

    /** Remembers [device] as the HR Strap; null forgets it, so the next connection scans afresh. */
    suspend fun setRememberedStrap(device: RememberedStrap?)

    /** Whether the rider has done the one-time bike setup (the console's Auto Connect HR turned off). */
    val bikeSetupDone: Flow<Boolean>

    suspend fun setBikeSetupDone()
}

/** The bike the Ride Hub found once and connects to by address from then on. */
data class RememberedBike(val address: String, val name: String)

/** The HR Strap the Ride Hub found once and connects to by address from then on. */
data class RememberedStrap(val address: String, val name: String)

/** Where the wizard's ride length starts: Endurance has its own, every other family shares one. */
data class DefaultLengths(val enduranceMinutes: Int = 60, val otherMinutes: Int = 45) {
    fun minutesFor(family: WorkoutFamily): Int =
        if (family == WorkoutFamily.Endurance) enduranceMinutes else otherMinutes
}
