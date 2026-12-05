package com.spincyclecast.hub

import android.Manifest
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.google.android.gms.common.api.ApiException
import com.spincyclecast.hub.ride.RidePlan
import kotlinx.coroutines.launch
import java.time.Clock

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val environment = (application as RideHubApplication).environment
        val youTubeAccount = (application as RideHubApplication).youTubeAccount
        setContent {
            val viewModel: RideHubViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        RideHubViewModel(
                            rideHub = environment.rideHub,
                            startRideService = { plan, queue -> RideService.start(applicationContext, plan, queue) },
                            resumeRideService = { rideId -> RideService.resume(applicationContext, rideId) },
                        )
                    }
                },
            )
            val riderViewModel: RiderSettingsViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        RiderSettingsViewModel(environment.steadyWatts, (application as RideHubApplication).riderSettings)
                    }
                },
            )
            val queueViewModel: RideQueueViewModel = viewModel(
                factory = viewModelFactory {
                    initializer { RideQueueViewModel((application as RideHubApplication).youTube, Clock.systemDefaultZone()) }
                },
            )
            val debugViewModel: DebugSettingsViewModel = viewModel(
                factory = viewModelFactory {
                    initializer { DebugSettingsViewModel(application, environment) }
                },
            )
            val state by viewModel.state.collectAsStateWithLifecycle()
            val debug by debugViewModel.state.collectAsStateWithLifecycle()
            val steadyWattsChanges by riderViewModel.steadyWattsChanges.collectAsStateWithLifecycle()
            val hrBand by riderViewModel.hrBand.collectAsStateWithLifecycle()
            val defaultLengths by riderViewModel.defaultLengths.collectAsStateWithLifecycle()
            val shapeRotation by viewModel.shapeRotation.collectAsStateWithLifecycle()
            val weeklyPlan by viewModel.weeklyPlan.collectAsStateWithLifecycle()
            val overlaySide by riderViewModel.lastOverlaySide.collectAsStateWithLifecycle()
            val feed by queueViewModel.feed.collectAsStateWithLifecycle()
            val feedFilter by queueViewModel.filter.collectAsStateWithLifecycle()
            val queue by queueViewModel.queue.collectAsStateWithLifecycle()
            val youTubeSignedIn by youTubeAccount.signedIn.collectAsStateWithLifecycle()
            val scope = rememberCoroutineScope()
            val signInLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
                if (youTubeAccount.completeSignIn(it.data)) queueViewModel.refreshFeed()
            }
            // Signing in happens once; afterwards Google hands out tokens without asking.
            val signInToYouTube: () -> Unit = {
                scope.launch {
                    val screen = try {
                        youTubeAccount.signInScreen()
                    } catch (_: ApiException) {
                        Toast.makeText(this@MainActivity, R.string.youtube_sign_in_failed, Toast.LENGTH_LONG).show()
                        return@launch
                    }
                    if (screen == null) {
                        queueViewModel.refreshFeed()
                    } else {
                        signInLauncher.launch(IntentSenderRequest.Builder(screen).build())
                    }
                }
            }
            var showDebugSettings by rememberSaveable { mutableStateOf(false) }
            var showSettings by rememberSaveable { mutableStateOf(false) }
            // The plan waiting on the notification permission answer.
            var pendingPlan by remember { mutableStateOf<RidePlan?>(null) }
            // Every ride takes the queue built for it, so the next one starts empty.
            val startWithQueue = { plan: RidePlan -> viewModel.startRide(plan, queueViewModel.takeQueue()) }
            // The ride notification needs the permission, but a ride starts with or without it.
            val askForNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
                pendingPlan?.let(startWithQueue)
                pendingPlan = null
            }
            val startRide = { plan: RidePlan ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pendingPlan = plan
                    askForNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    startWithQueue(plan)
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
                } else if (showSettings && state == RideHubState.Start && steadyWattsChanges != null) {
                    LaunchedEffect(Unit) { youTubeAccount.accessToken() }
                    SettingsScreen(
                        steadyWattsChanges = steadyWattsChanges.orEmpty(),
                        hrBand = hrBand,
                        defaultLengths = defaultLengths,
                        onEditSteadyWatts = riderViewModel::editSteadyWatts,
                        onHrBandChange = riderViewModel::setHrBand,
                        onDefaultLengthsChange = riderViewModel::setDefaultLengths,
                        youTubeSignedIn = youTubeSignedIn,
                        onSignInToYouTube = signInToYouTube,
                        onBack = { showSettings = false },
                    )
                } else {
                    when (val current = state) {
                        null -> Loading()
                        RideHubState.Start -> {
                            val steadyWatts = steadyWattsChanges?.firstOrNull()?.newWatts
                            val rotation = shapeRotation
                            val plan = weeklyPlan
                            when {
                                steadyWattsChanges == null || rotation == null || plan == null -> Loading()
                                // First use: Workouts scale from Steady Watts, so it comes first.
                                steadyWatts == null -> SteadyWattsEntryScreen(onSave = riderViewModel::enterSteadyWatts)
                                else -> {
                                    // The feed refreshes in the background whenever the pre-ride screen opens.
                                    LaunchedEffect(Unit) { queueViewModel.refreshFeed() }
                                    WizardScreen(
                                        steadyWatts = steadyWatts,
                                        defaultLengths = defaultLengths,
                                        shapeRotation = rotation,
                                        weeklyPlan = plan,
                                        queue = queue,
                                        overlaySide = overlaySide,
                                        onStartRide = startRide,
                                        onOpenSettings = { showSettings = true },
                                        onOpenDebugSettings = { showDebugSettings = true },
                                        queueBuilder = { rideLengthSeconds, onDone ->
                                            RideQueueBuilderScreen(
                                                feed = feed,
                                                filter = feedFilter,
                                                queue = queue,
                                                rideLengthSeconds = rideLengthSeconds,
                                                onFilterChange = queueViewModel::setFilter,
                                                onAdd = queueViewModel::add,
                                                onRemove = queueViewModel::remove,
                                                onMove = queueViewModel::move,
                                                onSignIn = signInToYouTube,
                                                onRetry = queueViewModel::refreshFeed,
                                                onDone = onDone,
                                            )
                                        },
                                    )
                                }
                            }
                        }
                        is RideHubState.ResumeOffer -> Box {
                            // The dialog has no way past it, so the screen behind is blank.
                            Surface(Modifier.fillMaxSize()) {}
                            ResumeDialog(
                                ride = current.ride,
                                onResume = { viewModel.resumeRide(current.ride.rideId) },
                                onEndAndSave = { viewModel.endIncompleteRide(current.ride.rideId) },
                                onDiscard = { viewModel.discardIncompleteRide(current.ride.rideId) },
                            )
                        }
                        is RideHubState.Riding -> RideScreen(
                            current.ride,
                            onPause = viewModel::pause,
                            onResume = viewModel::resume,
                            onEndRide = viewModel::endRide,
                        )
                        is RideHubState.Ended -> SummaryScreen(
                            summary = current.summary,
                            offersDiscard = current.offersDiscard,
                            workoutFamily = current.workoutFamily,
                            workoutShape = current.workoutShape,
                            steps = current.steps,
                            nudgedSteadyWatts = current.nudgedSteadyWatts,
                            steadyWattsOffer = current.steadyWattsOffer,
                            notEvidence = current.notEvidence,
                            onAnswerSteadyWattsOffer = viewModel::answerSteadyWattsOffer,
                            onDone = viewModel::done,
                            onDelete = { viewModel.deleteRide(current.rideId) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Loading() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}
