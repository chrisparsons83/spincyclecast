package com.spincyclecast.hub

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.spincyclecast.hub.debug.DebugState
import com.spincyclecast.hub.debug.RideHubEnvironment
import com.spincyclecast.hub.debug.TelemetrySourceChoice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** What debug settings shows: the chosen source and database, and the last action's result. */
data class DebugUiState(
    val debug: DebugState,
    val message: String? = null,
)

/** Runs the debug actions against the app's [RideHubEnvironment]. */
class DebugSettingsViewModel(
    private val application: Application,
    private val environment: RideHubEnvironment,
) : ViewModel() {

    private val message = MutableStateFlow<String?>(null)

    val state: StateFlow<DebugUiState> =
        combine(environment.debug, message) { debug, message -> DebugUiState(debug, message) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, DebugUiState(environment.debug.value))

    fun choose(choice: TelemetrySourceChoice) = runDebugAction { environment.choose(choice) }

    /** Lists the real rides recorded since debug settings last looked. */
    fun refreshReplayRides() = runDebugAction { environment.refreshReplayRides() }

    fun resetSandbox() = runDebugAction(application.getString(R.string.sandbox_reset)) { environment.resetSandbox() }

    fun recomputeAllSummaries() = runDebugAction {
        val rebuilt = environment.recomputeAllSummaries()
        message.value = application.getString(R.string.summaries_rebuilt, rebuilt)
    }

    /** Runs [action], showing [success] when it works or the error when it fails. */
    private fun runDebugAction(success: String? = null, action: suspend () -> Unit) {
        viewModelScope.launch {
            message.value = null
            try {
                action()
                if (success != null) message.value = success
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                message.value = application.getString(R.string.debug_settings_failed, error.message.orEmpty())
            }
        }
    }
}
