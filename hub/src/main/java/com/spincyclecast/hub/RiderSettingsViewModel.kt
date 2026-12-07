package com.spincyclecast.hub

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.spincyclecast.hub.settings.DefaultLengths
import com.spincyclecast.hub.settings.FallbackChannel
import com.spincyclecast.hub.settings.HrBand
import com.spincyclecast.hub.settings.RememberedBike
import com.spincyclecast.hub.settings.RememberedStrap
import com.spincyclecast.hub.settings.RiderSettings
import com.spincyclecast.hub.storage.SteadyWattsChange
import com.spincyclecast.hub.storage.SteadyWattsChangeReason
import com.spincyclecast.hub.workout.SteadyWattsLog
import com.spincyclecast.shared.OverlaySide
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Steady Watts and the rider's settings, for first use, the wizard and the
 * settings screen. Steady Watts follows the database in use, so a Sandbox has
 * its own copy.
 */
class RiderSettingsViewModel(
    private val steadyWattsLog: StateFlow<SteadyWattsLog?>,
    private val settings: RiderSettings,
) : ViewModel() {

    /** Every Steady Watts change, newest first; null while loading, empty before first use. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val steadyWattsChanges: StateFlow<List<SteadyWattsChange>?> = steadyWattsLog
        .flatMapLatest { log -> log?.changes ?: flowOf(null) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val hrBand: StateFlow<HrBand> =
        settings.enduranceHrBand.stateIn(viewModelScope, SharingStarted.Eagerly, HrBand.Default)

    val defaultLengths: StateFlow<DefaultLengths> =
        settings.defaultLengths.stateIn(viewModelScope, SharingStarted.Eagerly, DefaultLengths())

    /** The channel whose live stream ends every Ride Queue; null when none is chosen. */
    val fallbackChannel: StateFlow<FallbackChannel?> =
        settings.fallbackChannel.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun setFallbackChannel(channel: FallbackChannel?) {
        viewModelScope.launch { settings.setFallbackChannel(channel) }
    }

    /** The side the Telemetry Overlay starts each ride on: the last side used. */
    val lastOverlaySide: StateFlow<OverlaySide> =
        settings.lastOverlaySide.stateIn(viewModelScope, SharingStarted.Eagerly, OverlaySide.Right)

    /** The bike found on first use; null until found or once forgotten. */
    val rememberedBike: StateFlow<RememberedBike?> =
        settings.rememberedBike.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** "Forget device": the bike is dropped and the next connection scans for one afresh. */
    fun forgetBike() {
        viewModelScope.launch { settings.setRememberedBike(null) }
    }

    /** The HR Strap found on first use; null until found or once forgotten. */
    val rememberedStrap: StateFlow<RememberedStrap?> =
        settings.rememberedStrap.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** "Forget device": the strap is dropped and the next connection scans for one afresh. */
    fun forgetStrap() {
        viewModelScope.launch { settings.setRememberedStrap(null) }
    }

    /** Whether the one-time bike setup is done; true until read, so the setup never flashes up for a rider who has done it. */
    val bikeSetupDone: StateFlow<Boolean> =
        settings.bikeSetupDone.stateIn(viewModelScope, SharingStarted.Eagerly, true)

    /** The rider has turned off the console's Auto Connect HR: the setup step isn't shown again. */
    fun finishBikeSetup() {
        viewModelScope.launch { settings.setBikeSetupDone() }
    }

    /** The rider's first Steady Watts. */
    fun enterSteadyWatts(watts: Int) = changeSteadyWatts(watts, SteadyWattsChangeReason.Initial)

    /** The rider's own edit in settings. */
    fun editSteadyWatts(watts: Int) = changeSteadyWatts(watts, SteadyWattsChangeReason.ManualEdit)

    fun setHrBand(band: HrBand) {
        viewModelScope.launch { settings.setEnduranceHrBand(band) }
    }

    fun setDefaultLengths(lengths: DefaultLengths) {
        viewModelScope.launch { settings.setDefaultLengths(lengths) }
    }

    private fun changeSteadyWatts(watts: Int, reason: SteadyWattsChangeReason) {
        val log = steadyWattsLog.value ?: return
        viewModelScope.launch { log.change(watts, reason) }
    }
}
