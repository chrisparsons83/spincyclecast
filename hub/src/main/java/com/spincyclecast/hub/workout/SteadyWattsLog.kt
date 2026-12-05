package com.spincyclecast.hub.workout

import com.spincyclecast.hub.storage.SteadyWattsChange
import com.spincyclecast.hub.storage.SteadyWattsChangeReason
import com.spincyclecast.hub.storage.SteadyWattsDao
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Clock

/**
 * The rider's Steady Watts, kept as its change log: every change is a row with
 * its date, old and new value and reason, and the current value is the latest.
 * Null until the rider first enters it.
 */
class SteadyWattsLog(private val dao: SteadyWattsDao, private val wallClock: Clock) {

    /** Every change, newest first. */
    val changes: Flow<List<SteadyWattsChange>> = dao.changes()

    /** The current Steady Watts as it changes; null until first entered. */
    val currentWatts: Flow<Int?> = changes.map { it.firstOrNull()?.newWatts }

    suspend fun current(): Int? = dao.latest()?.newWatts

    /** Logs a change to [watts]; nothing is logged when it already is [watts]. */
    suspend fun change(watts: Int, reason: SteadyWattsChangeReason) {
        val old = current()
        if (old == watts) return
        dao.insert(SteadyWattsChange(changedAt = wallClock.instant(), oldWatts = old, newWatts = watts, reason = reason))
    }
}
