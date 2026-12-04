package com.spincyclecast.hub

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val rideHub = (application as RideHubApplication).rideHub
        setContent {
            val viewModel: RideHubViewModel = viewModel(
                factory = viewModelFactory {
                    initializer { RideHubViewModel(rideHub) { RideService.start(applicationContext) } }
                },
            )
            val state by viewModel.state.collectAsStateWithLifecycle()
            // The ride notification needs the permission, but a ride starts with or without it.
            val askForNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
                viewModel.startFreeRide()
            }
            MaterialTheme {
                when (val current = state) {
                    RideHubState.Start -> StartScreen(
                        onStartFreeRide = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                askForNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                viewModel.startFreeRide()
                            }
                        },
                    )
                    is RideHubState.Riding -> RideScreen(
                        current.ride.recorder,
                        onPause = viewModel::pause,
                        onResume = viewModel::resume,
                        onEndRide = viewModel::endRide,
                    )
                    is RideHubState.Ended -> SummaryScreen(
                        summary = current.summary,
                        offersDiscard = current.offersDiscard,
                        onDone = viewModel::done,
                        onDelete = { viewModel.deleteRide(current.rideId) },
                    )
                }
            }
        }
    }
}
