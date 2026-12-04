package com.spincyclecast.hub

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.spincyclecast.hub.telemetry.TelemetrySource
import kotlinx.coroutines.flow.StateFlow

class RideHubViewModel(source: TelemetrySource) : ViewModel() {
    val numbers: StateFlow<LiveNumbers> = LiveTelemetry(source, viewModelScope).numbers
}
