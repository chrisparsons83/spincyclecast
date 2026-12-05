package com.spincyclecast.hub.settings

import kotlinx.coroutines.flow.MutableStateFlow

/** Rider settings held in memory, for tests that need settings but not DataStore. */
class MemoryRiderSettings(band: HrBand = HrBand.Default, lengths: DefaultLengths = DefaultLengths()) : RiderSettings {
    override val enduranceHrBand = MutableStateFlow(band)
    override val defaultLengths = MutableStateFlow(lengths)

    override suspend fun setEnduranceHrBand(band: HrBand) {
        enduranceHrBand.value = band
    }

    override suspend fun setDefaultLengths(lengths: DefaultLengths) {
        defaultLengths.value = lengths
    }
}
