package com.spincyclecast.hub.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.spincyclecast.shared.OverlaySide
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.riderDataStore: DataStore<Preferences> by preferencesDataStore(name = "rider-settings")

/** Keeps the rider's settings in DataStore; anything never set reads as its default. */
class DataStoreRiderSettings(private val dataStore: DataStore<Preferences>) : RiderSettings {

    private val preferences: Flow<Preferences> =
        dataStore.data.catch { error -> if (error is IOException) emit(emptyPreferences()) else throw error }

    override val enduranceHrBand: Flow<HrBand> = preferences.map {
        HrBand(
            lowBpm = it[HR_BAND_LOW] ?: HrBand.Default.lowBpm,
            highBpm = it[HR_BAND_HIGH] ?: HrBand.Default.highBpm,
        )
    }

    override val defaultLengths: Flow<DefaultLengths> = preferences.map {
        val defaults = DefaultLengths()
        DefaultLengths(
            enduranceMinutes = it[ENDURANCE_MINUTES] ?: defaults.enduranceMinutes,
            otherMinutes = it[OTHER_MINUTES] ?: defaults.otherMinutes,
        )
    }

    override val lastOverlaySide: Flow<OverlaySide> = preferences.map { preferences ->
        preferences[LAST_OVERLAY_SIDE]?.let { name -> OverlaySide.entries.find { it.name == name } } ?: OverlaySide.Right
    }

    override val rememberedBike: Flow<RememberedBike?> = preferences.map { preferences ->
        val address = preferences[BIKE_ADDRESS] ?: return@map null
        RememberedBike(address, preferences[BIKE_NAME].orEmpty())
    }

    override val rememberedStrap: Flow<RememberedStrap?> = preferences.map { preferences ->
        val address = preferences[STRAP_ADDRESS] ?: return@map null
        RememberedStrap(address, preferences[STRAP_NAME].orEmpty())
    }

    override val fallbackChannel: Flow<FallbackChannel?> = preferences.map { preferences ->
        val id = preferences[FALLBACK_CHANNEL_ID] ?: return@map null
        FallbackChannel(id, preferences[FALLBACK_CHANNEL_TITLE].orEmpty())
    }

    override val bikeSetupDone: Flow<Boolean> = preferences.map { it[BIKE_SETUP_DONE] ?: false }

    override suspend fun setBikeSetupDone(done: Boolean) {
        dataStore.edit { it[BIKE_SETUP_DONE] = done }
    }

    override suspend fun setEnduranceHrBand(band: HrBand) {
        dataStore.edit {
            it[HR_BAND_LOW] = band.lowBpm
            it[HR_BAND_HIGH] = band.highBpm
        }
    }

    override suspend fun setDefaultLengths(lengths: DefaultLengths) {
        dataStore.edit {
            it[ENDURANCE_MINUTES] = lengths.enduranceMinutes
            it[OTHER_MINUTES] = lengths.otherMinutes
        }
    }

    override suspend fun setLastOverlaySide(side: OverlaySide) {
        dataStore.edit { it[LAST_OVERLAY_SIDE] = side.name }
    }

    override suspend fun setFallbackChannel(channel: FallbackChannel?) {
        dataStore.edit {
            if (channel == null) {
                it.remove(FALLBACK_CHANNEL_ID)
                it.remove(FALLBACK_CHANNEL_TITLE)
            } else {
                it[FALLBACK_CHANNEL_ID] = channel.id
                it[FALLBACK_CHANNEL_TITLE] = channel.title
            }
        }
    }

    override suspend fun setRememberedBike(device: RememberedBike?) {
        dataStore.edit {
            if (device == null) {
                it.remove(BIKE_ADDRESS)
                it.remove(BIKE_NAME)
            } else {
                it[BIKE_ADDRESS] = device.address
                it[BIKE_NAME] = device.name
            }
        }
    }

    override suspend fun setRememberedStrap(device: RememberedStrap?) {
        dataStore.edit {
            if (device == null) {
                it.remove(STRAP_ADDRESS)
                it.remove(STRAP_NAME)
            } else {
                it[STRAP_ADDRESS] = device.address
                it[STRAP_NAME] = device.name
            }
        }
    }

    companion object {
        fun forContext(context: Context): DataStoreRiderSettings =
            DataStoreRiderSettings(context.applicationContext.riderDataStore)

        private val HR_BAND_LOW = intPreferencesKey("endurance_hr_band_low")
        private val HR_BAND_HIGH = intPreferencesKey("endurance_hr_band_high")
        private val ENDURANCE_MINUTES = intPreferencesKey("default_length_endurance")
        private val OTHER_MINUTES = intPreferencesKey("default_length_other")
        private val LAST_OVERLAY_SIDE = stringPreferencesKey("last_overlay_side")
        private val BIKE_ADDRESS = stringPreferencesKey("bike_address")
        private val BIKE_NAME = stringPreferencesKey("bike_name")
        private val STRAP_ADDRESS = stringPreferencesKey("strap_address")
        private val STRAP_NAME = stringPreferencesKey("strap_name")
        private val FALLBACK_CHANNEL_ID = stringPreferencesKey("fallback_channel_id")
        private val FALLBACK_CHANNEL_TITLE = stringPreferencesKey("fallback_channel_title")
        private val BIKE_SETUP_DONE = booleanPreferencesKey("bike_setup_done")
    }
}
