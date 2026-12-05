package com.spincyclecast.hub

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val environment = (application as RideHubApplication).environment
        setContent {
            val viewModel: RideHubViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        RideHubViewModel(
                            rideHub = environment.rideHub,
                            startRideService = { RideService.start(applicationContext) },
                            resumeRideService = { rideId -> RideService.resume(applicationContext, rideId) },
                        )
                    }
                },
            )
            val debugViewModel: DebugSettingsViewModel = viewModel(
                factory = viewModelFactory {
                    initializer { DebugSettingsViewModel(application, environment) }
                },
            )
            val state by viewModel.state.collectAsStateWithLifecycle()
            val debug by debugViewModel.state.collectAsStateWithLifecycle()
            var showDebugSettings by rememberSaveable { mutableStateOf(false) }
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
                if (showDebugSettings) {
                    LaunchedEffect(Unit) { debugViewModel.refreshReplayRides() }
                    DebugScreen(
                        state = debug,
                        onChoose = debugViewModel::choose,
                        onResetSandbox = debugViewModel::resetSandbox,
                        onRecomputeAllSummaries = debugViewModel::recomputeAllSummaries,
                        onBack = { showDebugSettings = false },
                    )
                } else {
                    when (val current = state) {
                        null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                        RideHubState.Start -> StartScreen(
                            onStartFreeRide = startFreeRide,
                            onOpenDebugSettings = { showDebugSettings = true },
                        )
                        is RideHubState.ResumeOffer -> Box {
                            // The dialog has no way past it, so the start screen behind is decoration.
                            StartScreen(onStartFreeRide = {}, onOpenDebugSettings = {})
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
}
