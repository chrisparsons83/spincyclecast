package com.spincyclecast.hub.debug

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.debugDataStore: DataStore<Preferences> by preferencesDataStore(name = "debug-settings")

/** Stores the debug Telemetry Source choice in DataStore, alongside the app's other settings. */
class DataStoreDebugSettings(private val dataStore: DataStore<Preferences>) : DebugSettings {

    override val telemetrySource: Flow<TelemetrySourceChoice> =
        dataStore.data
            .catch { error -> if (error is IOException) emit(emptyPreferences()) else throw error }
            .map { preferences -> preferences[TELEMETRY_SOURCE].decodeTelemetrySource() }

    override suspend fun setTelemetrySource(choice: TelemetrySourceChoice) {
        dataStore.edit { preferences -> preferences[TELEMETRY_SOURCE] = choice.encode() }
    }

    companion object {
        /** The app's one settings file. */
        fun forContext(context: Context): DataStoreDebugSettings =
            DataStoreDebugSettings(context.applicationContext.debugDataStore)

        private val TELEMETRY_SOURCE = stringPreferencesKey("telemetry_source")
    }
}

internal fun TelemetrySourceChoice.encode(): String = when (this) {
    TelemetrySourceChoice.Real -> "real"
    TelemetrySourceChoice.Simulated -> "simulated"
    is TelemetrySourceChoice.Replay -> "replay:$rideId"
}

/** Real for anything missing or unreadable, so the bike is read unless the rider chose otherwise. */
internal fun String?.decodeTelemetrySource(): TelemetrySourceChoice = when {
    this == "simulated" -> TelemetrySourceChoice.Simulated
    this != null && startsWith("replay:") ->
        removePrefix("replay:").toLongOrNull()?.let(TelemetrySourceChoice::Replay) ?: TelemetrySourceChoice.Real
    else -> TelemetrySourceChoice.Real
}
