package com.spincyclecast.hub.storage

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.time.Instant

/**
 * One change to the rider's Steady Watts. The log is the only record of Steady
 * Watts: the current value is the latest entry.
 */
@Entity(tableName = "steady_watts_change")
data class SteadyWattsChange(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val changedAt: Instant,
    /** Null for the first entry, when the rider first set Steady Watts. */
    val oldWatts: Int?,
    val newWatts: Int,
    val reason: SteadyWattsChangeReason,
)

enum class SteadyWattsChangeReason { Initial, AcceptedSuggestion, AcceptedGapCut, ManualEdit }
