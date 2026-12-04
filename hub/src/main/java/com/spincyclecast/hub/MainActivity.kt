package com.spincyclecast.hub

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.spincyclecast.hub.telemetry.DemoRide
import com.spincyclecast.hub.telemetry.SimulatedTelemetrySource
import com.spincyclecast.hub.telemetry.SystemMonotonicClock

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val rideHub: RideHubViewModel = viewModel(
                factory = viewModelFactory {
                    initializer { RideHubViewModel(SimulatedTelemetrySource(DemoRide, SystemMonotonicClock)) }
                },
            )
            val numbers by rideHub.numbers.collectAsStateWithLifecycle()
            MaterialTheme {
                LiveNumbersScreen(numbers)
            }
        }
    }
}
