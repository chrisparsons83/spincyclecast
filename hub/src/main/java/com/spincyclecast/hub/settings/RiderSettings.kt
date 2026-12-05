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

    suspend fun setEnduranceHrBand(band: HrBand)

    suspend fun setDefaultLengths(lengths: DefaultLengths)

    suspend fun setLastOverlaySide(side: OverlaySide)
}

/** Where the wizard's ride length starts: Endurance has its own, every other family shares one. */
data class DefaultLengths(val enduranceMinutes: Int = 60, val otherMinutes: Int = 45) {
    fun minutesFor(family: WorkoutFamily): Int =
        if (family == WorkoutFamily.Endurance) enduranceMinutes else otherMinutes
}
