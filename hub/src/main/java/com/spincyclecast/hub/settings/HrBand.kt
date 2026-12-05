package com.spincyclecast.hub.settings

/** The rider's Endurance HR band: the heart rate Endurance rides are held in, inclusive. */
data class HrBand(val lowBpm: Int, val highBpm: Int) {
    companion object {
        val Default = HrBand(120, 130)
    }
}
