package com.spincyclecast.hub

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.spincyclecast.hub.debug.TelemetrySourceChoice
import com.spincyclecast.hub.ride.RidePlan
import com.spincyclecast.hub.storage.WorkoutFamily
import com.spincyclecast.hub.telemetry.AndroidBikeRadio
import com.spincyclecast.hub.telemetry.BikeStatus
import com.spincyclecast.hub.telemetry.StrapStatus
import com.spincyclecast.hub.tv.TvOverlay
import kotlinx.coroutines.flow.first
import java.time.Clock

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Edge to edge on purpose: the backdrop runs behind both bars, whose
        // icons stay light over it, and each screen pads itself clear of them.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        val environment = (application as RideHubApplication).environment
        val youTubeAccount = (application as RideHubApplication).youTubeAccount
        setContent {
            val queueViewModel: RideQueueViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        RideQueueViewModel(
                            (application as RideHubApplication).youTube,
                            Clock.systemDefaultZone(),
                            region = (application as RideHubApplication).riderCountry(),
                            fallbackChannel = { (application as RideHubApplication).riderSettings.fallbackChannel.first() },
                            watchProgress = environment.watchProgress,
                        )
                    }
                },
            )
            val viewModel: RideHubViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        RideHubViewModel(
                            rideHub = environment.rideHub,
                            startRideService = { plan, queue -> RideService.start(applicationContext, plan, queue) },
                            resumeRideService = { rideId -> RideService.resume(applicationContext, rideId) },
                            queue = { queueViewModel.queue.value },
                            clearQueue = queueViewModel::clearQueue,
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
            val debugViewModel: DebugSettingsViewModel = viewModel(
                factory = viewModelFactory {
                    initializer { DebugSettingsViewModel(application, environment) }
                },
            )
            val backupViewModel: BackupViewModel = viewModel(
                factory = viewModelFactory {
                    initializer { BackupViewModel(application, environment) }
                },
            )
            val backup by backupViewModel.state.collectAsStateWithLifecycle()
            val exportBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
                if (uri != null) backupViewModel.export { contentResolver.openOutputStream(uri) }
            }
            val restoreBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                if (uri != null) backupViewModel.restore { contentResolver.openInputStream(uri) }
            }
            val state by viewModel.state.collectAsStateWithLifecycle()
            val debug by debugViewModel.state.collectAsStateWithLifecycle()
            val steadyWattsChanges by riderViewModel.steadyWattsChanges.collectAsStateWithLifecycle()
            val hrBand by riderViewModel.hrBand.collectAsStateWithLifecycle()
            val defaultLengths by riderViewModel.defaultLengths.collectAsStateWithLifecycle()
            val shapeRotation by viewModel.shapeRotation.collectAsStateWithLifecycle()
            val weeklyPlan by viewModel.weeklyPlan.collectAsStateWithLifecycle()
            val overlaySide by riderViewModel.lastOverlaySide.collectAsStateWithLifecycle()
            val queueSources by queueViewModel.sources.collectAsStateWithLifecycle()
            val queue by queueViewModel.queue.collectAsStateWithLifecycle()
            val fallbackNotice by queueViewModel.fallbackNotice.collectAsStateWithLifecycle()
            val watchProgress by queueViewModel.watchProgress.collectAsStateWithLifecycle()
            val fallbackChannel by riderViewModel.fallbackChannel.collectAsStateWithLifecycle()
            val youTubeSignedIn by youTubeAccount.signedIn.collectAsStateWithLifecycle()
            val rememberedBike by riderViewModel.rememberedBike.collectAsStateWithLifecycle()
            val rememberedStrap by riderViewModel.rememberedStrap.collectAsStateWithLifecycle()
            val bikeSetupDone by riderViewModel.bikeSetupDone.collectAsStateWithLifecycle()
            val tvStatus by (application as RideHubApplication).tvLink.status.collectAsStateWithLifecycle()
            val tvPlaylistStatus by (application as RideHubApplication).tvLink.playlistStatus.collectAsStateWithLifecycle()
            val tvLink = (application as RideHubApplication).tvLink
            val tvOverlay by tvLink.overlay.collectAsStateWithLifecycle(initialValue = TvOverlay(overlaySide, visible = true))
            // Collecting keeps the bike connected while the app is on screen.
            val bike by environment.bikeStatus.collectAsStateWithLifecycle(initialValue = BikeStatus.Idle)
            // The strap is optional: collecting keeps it connected too, and nothing waits for it.
            val strap by environment.strapStatus.collectAsStateWithLifecycle(initialValue = null)
            // The bike connection notices the grant on its own.
            val askForBluetooth = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}
            val allowBluetooth = { askForBluetooth.launch(AndroidBikeRadio.PERMISSIONS.toTypedArray()) }
            val signInToYouTube = rememberYouTubeSignIn(youTubeAccount, onSignedIn = queueViewModel::onSignedIn)
            var showDebugSettings by rememberSaveable { mutableStateOf(false) }
            var showSettings by rememberSaveable { mutableStateOf(false) }
            var showHistory by rememberSaveable { mutableStateOf(false) }
            // The family History's Start button picked, for the wizard to open with.
            var pickedFamily by rememberSaveable { mutableStateOf<WorkoutFamily?>(null) }
            val history by viewModel.history.collectAsStateWithLifecycle()
            val openedRide by viewModel.openedRide.collectAsStateWithLifecycle()
            // The plan waiting on the notification permission answer.
            var pendingPlan by remember { mutableStateOf<RidePlan?>(null) }
            // The ride notification needs the permission, but a ride starts with or without it.
            val askForNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
                pendingPlan?.let(viewModel::startRide)
                pendingPlan = null
            }
            val startRide = { plan: RidePlan ->
                pickedFamily = null
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pendingPlan = plan
                    askForNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    viewModel.startRide(plan)
                }
            }
            val ride = openedRide
            RideHubTheme {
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
                    LaunchedEffect(Unit) { youTubeAccount.checkSignedIn() }
                    SettingsScreen(
                        steadyWattsChanges = steadyWattsChanges.orEmpty(),
                        hrBand = hrBand,
                        defaultLengths = defaultLengths,
                        onEditSteadyWatts = riderViewModel::editSteadyWatts,
                        onHrBandChange = riderViewModel::setHrBand,
                        onDefaultLengthsChange = riderViewModel::setDefaultLengths,
                        youTubeSignedIn = youTubeSignedIn,
                        onSignInToYouTube = signInToYouTube,
                        fallbackChannel = fallbackChannel,
                        subscriptions = queueSources.feed.subscriptions,
                        subscriptionsStatus = queueSources.feed.status,
                        onLoadSubscriptions = queueViewModel::loadSubscriptions,
                        onFallbackChannelChange = riderViewModel::setFallbackChannel,
                        onBack = { showSettings = false },
                        version = BuildConfig.VERSION_NAME,
                        rememberedBike = rememberedBike,
                        onForgetBike = riderViewModel::forgetBike,
                        rememberedStrap = rememberedStrap,
                        onForgetStrap = riderViewModel::forgetStrap,
                        onExportBackup = { exportBackup.launch(backupViewModel.suggestedFileName()) },
                        onRestoreBackup = { restoreBackup.launch(arrayOf("application/zip", "application/octet-stream")) },
                        backupMessage = backup.message,
                        backupWorking = backup.working,
                    )
                } else if (state == RideHubState.Start && ride != null) {
                    RideDetailScreen(
                        ride,
                        onBack = viewModel::closeRide,
                        onDelete = viewModel::deleteOpenedRide,
                    )
                } else if (showHistory && state == RideHubState.Start) {
                    LaunchedEffect(Unit) { viewModel.loadHistory() }
                    when (val current = history) {
                        null -> Loading()
                        else -> HistoryScreen(
                            history = current,
                            onStartRide = { family ->
                                pickedFamily = family
                                showHistory = false
                            },
                            onOpenRide = viewModel::openRide,
                            onBack = { showHistory = false },
                        )
                    }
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
                                    LaunchedEffect(Unit) {
                                        queueViewModel.refreshFeed()
                                        queueViewModel.refreshFallback()
                                    }
                                    WizardScreen(
                                        steadyWatts = steadyWatts,
                                        defaultLengths = defaultLengths,
                                        shapeRotation = rotation,
                                        weeklyPlan = plan,
                                        queue = queue,
                                        fallbackNotice = fallbackNotice,
                                        watchProgress = watchProgress,
                                        overlaySide = overlaySide,
                                        onStartRide = startRide,
                                        onOpenSettings = {
                                            pickedFamily = null
                                            showSettings = true
                                        },
                                        onOpenDebugSettings = {
                                            pickedFamily = null
                                            showDebugSettings = true
                                        },
                                        onOpenHistory = {
                                            pickedFamily = null
                                            showHistory = true
                                        },
                                        pickedFamily = pickedFamily,
                                        source = debug.debug.choice,
                                        switchingSource = debug.debug.busy,
                                        onUseRealBike = { debugViewModel.choose(TelemetrySourceChoice.Real) },
                                        bike = bike,
                                        strap = strap,
                                        onAllowBluetooth = allowBluetooth,
                                        bikeSetupDone = bikeSetupDone,
                                        onBikeSetupDone = riderViewModel::finishBikeSetup,
                                        tvStatus = tvStatus,
                                        tvPermissionMissing = tvOverlay.permissionMissing,
                                        checkTv = tvLink::check,
                                        queueBuilder = { rideLengthSeconds, onDone ->
                                            RideQueueBuilderScreen(
                                                sources = queueSources,
                                                queue = queue,
                                                fallbackNotice = fallbackNotice,
                                                watchProgress = watchProgress,
                                                rideLengthSeconds = rideLengthSeconds,
                                                actions = queueViewModel,
                                                onSignIn = signInToYouTube,
                                                onDone = onDone,
                                            )
                                        },
                                    )
                                }
                            }
                        }
                        // The dialog has no way past it, so the screen behind is the bare backdrop.
                        is RideHubState.ResumeOffer -> Box(Modifier.fillMaxSize()) {
                            ResumeDialog(
                                ride = current.ride,
                                onResume = { viewModel.resumeRide(current.ride.rideId) },
                                onEndAndSave = { viewModel.endIncompleteRide(current.ride.rideId) },
                                onDiscard = { viewModel.discardIncompleteRide(current.ride.rideId) },
                            )
                        }
                        is RideHubState.Riding -> RideScreen(
                            current,
                            tvStatus,
                            tvPlaylistStatus,
                            overlay = tvOverlay,
                            onDockOverlay = tvLink::dock,
                            onToggleOverlay = tvLink::toggleOverlay,
                            onSkipVideo = tvLink::skipVideo,
                            onTryPlaylistAgain = viewModel::retryPlaylist,
                            onPause = viewModel::pause,
                            onResume = viewModel::resume,
                            onEndRide = viewModel::endRide,
                            source = debug.debug.choice,
                        )
                        is RideHubState.Ended -> SummaryScreen(
                            current,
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
