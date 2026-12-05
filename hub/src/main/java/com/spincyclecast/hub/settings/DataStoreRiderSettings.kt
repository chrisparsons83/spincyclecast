package com.spincyclecast.hub.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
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

    companion object {
        fun forContext(context: Context): DataStoreRiderSettings =
            DataStoreRiderSettings(context.applicationContext.riderDataStore)

        private val HR_BAND_LOW = intPreferencesKey("endurance_hr_band_low")
        private val HR_BAND_HIGH = intPreferencesKey("endurance_hr_band_high")
        private val ENDURANCE_MINUTES = intPreferencesKey("default_length_endurance")
        private val OTHER_MINUTES = intPreferencesKey("default_length_other")
    }
}
