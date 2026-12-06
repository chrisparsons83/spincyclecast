package com.spincyclecast.hub.settings

import com.spincyclecast.shared.OverlaySide
import kotlinx.coroutines.flow.MutableStateFlow

/** Rider settings held in memory, for tests that need settings but not DataStore. */
class MemoryRiderSettings(band: HrBand = HrBand.Default, lengths: DefaultLengths = DefaultLengths()) : RiderSettings {
    override val enduranceHrBand = MutableStateFlow(band)
    override val defaultLengths = MutableStateFlow(lengths)
    override val lastOverlaySide = MutableStateFlow(OverlaySide.Right)
    override val rememberedBike = MutableStateFlow<RememberedDevice?>(null)

    override suspend fun setEnduranceHrBand(band: HrBand) {
        enduranceHrBand.value = band
    }

    override suspend fun setDefaultLengths(lengths: DefaultLengths) {
        defaultLengths.value = lengths
    }

    override suspend fun setLastOverlaySide(side: OverlaySide) {
        lastOverlaySide.value = side
    }

    override suspend fun setRememberedBike(device: RememberedDevice?) {
        rememberedBike.value = device
    }
}
