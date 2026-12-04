package com.spincyclecast.hub

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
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
                    initializer {
                        RideHubViewModel(
                            rideHub,
                            startRideService = { RideService.start(applicationContext) },
                            resumeRideService = { rideId -> RideService.resume(applicationContext, rideId) },
                        )
                    }
                },
            )
            val state by viewModel.state.collectAsStateWithLifecycle()
            // The ride notification needs the permission, but a ride starts with or without it.
            val askForNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
                viewModel.startFreeRide()
            }
            val startFreeRide = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    askForNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    viewModel.startFreeRide()
                }
            }
            MaterialTheme {
                when (val current = state) {
                    RideHubState.Start -> StartScreen(onStartFreeRide = startFreeRide)
                    is RideHubState.ResumeOffer -> Box {
                        // The dialog has no way past it, so the start screen behind is decoration.
                        StartScreen(onStartFreeRide = {})
                        ResumeDialog(
                            ride = current.ride,
                            onResume = { viewModel.resumeRide(current.ride.rideId) },
                            onEndAndSave = { viewModel.endIncompleteRide(current.ride.rideId) },
                            onDiscard = { viewModel.discardIncompleteRide(current.ride.rideId) },
                        )
                    }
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
