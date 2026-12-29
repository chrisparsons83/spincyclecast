package com.spincyclecast.hub

import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.size
import coil3.ColorImage
import com.spincyclecast.hub.debug.TelemetrySourceChoice
import com.spincyclecast.hub.queue.QueuedVideo
import com.spincyclecast.hub.ride.RidePlan
import com.spincyclecast.hub.settings.DefaultLengths
import com.spincyclecast.hub.settings.RememberedBike
import com.spincyclecast.hub.settings.RememberedStrap
import com.spincyclecast.hub.storage.WorkoutFamily
import com.spincyclecast.hub.telemetry.BikeStatus
import com.spincyclecast.hub.telemetry.StrapStatus
import com.spincyclecast.hub.tv.TvStatus
import com.spincyclecast.hub.workout.ShapeRotation
import com.spincyclecast.hub.workout.WeekStatus
import com.spincyclecast.hub.workout.WeeklyPlan
import com.spincyclecast.shared.OverlaySide
import kotlinx.coroutines.awaitCancellation
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The wizard as the rider taps through it, ending on step 4 (videos) with Start ride last. */
@RunWith(RobolectricTestRunner::class)
class WizardScreenTest {

    @get:Rule
    val compose = createComposeRule()

    @get:Rule
    val thumbnails = FakeThumbnails()

    private val started = mutableListOf<RidePlan>()
    private var builderOpen by mutableStateOf(false)

    private var historyOpened = 0
    private var bike by mutableStateOf<BikeStatus?>(null)
    private var strap by mutableStateOf<StrapStatus?>(null)
    private var bluetoothAsked = 0
    private var bikeSetupDone by mutableStateOf(false)
    private var source by mutableStateOf<TelemetrySourceChoice>(TelemetrySourceChoice.Real)
    private var switchingSource by mutableStateOf(false)
    private var realBikeAsked = 0
    private var suggestedFamily by mutableStateOf(WorkoutFamily.Endurance)
    private var tvStatus by mutableStateOf(TvStatus.NotFound)
    private var tvPermissionMissing by mutableStateOf(false)

    /** How many pre-ride checks of the TV Companion are running. */
    private var checksRunning = 0

    private fun showWizard(queue: List<QueuedVideo>, pickedFamily: WorkoutFamily? = null) {
        compose.setContent {
            MaterialTheme {
                WizardScreen(
                    steadyWatts = 150,
                    defaultLengths = DefaultLengths(enduranceMinutes = 30),
                    shapeRotation = ShapeRotation(emptyMap()),
                    weeklyPlan = WeeklyPlan(
                        suggestedFamily = suggestedFamily,
                        status = WeekStatus.OnPace,
                        ridesThisWeek = emptyList(),
                        daysLeft = 7,
                        possibleRides = 7,
                    ),
                    queue = queue,
                    overlaySide = OverlaySide.Left,
                    onStartRide = { started += it },
                    source = source,
                    switchingSource = switchingSource,
                    onUseRealBike = { realBikeAsked++ },
                    onOpenSettings = {},
                    onOpenDebugSettings = {},
                    onOpenHistory = { historyOpened++ },
                    pickedFamily = pickedFamily,
                    bike = bike,
                    strap = strap,
                    onAllowBluetooth = { bluetoothAsked++ },
                    bikeSetupDone = bikeSetupDone,
                    onBikeSetupDone = { bikeSetupDone = true },
                    tvStatus = tvStatus,
                    tvPermissionMissing = tvPermissionMissing,
                    checkTv = {
                        checksRunning++
                        try {
                            awaitCancellation()
                        } finally {
                            checksRunning--
                        }
                    },
                    queueBuilder = { rideLengthSeconds, onDone ->
                        builderOpen = true
                        Button(onClick = {
                            builderOpen = false
                            onDone()
                        }) { Text("Builder for $rideLengthSeconds s: Done") }
                    },
                )
            }
        }
    }

    private fun tap(text: String) = compose.onNodeWithText(text).performScrollTo().performClick()

    private val rookEndgames = QueuedVideo("v1", "Rook endgames", "Chess Club", 25 * 60, live = false, fallbackChannel = false)

    @Test
    fun `step 4 lists each video with its number, its thumbnail and the length on it`() {
        showWizard(queue = listOf(rookEndgames), pickedFamily = WorkoutFamily.Endurance)
        compose.onNodeWithText("Next").performScrollTo().performClick()
        compose.waitForIdle()

        assertEquals(listOf("https://i.ytimg.com/vi/v1/mqdefault.jpg"), thumbnails.requested.distinct())
        compose.onNode(hasText("1") and hasText("25:00") and hasText("Rook endgames") and hasText("Chess Club")).assertExists()
    }

    @Test
    fun `a picture that fails on step 4 leaves its row the size of one that arrived, with the length on it`() {
        thumbnails.picture = { address -> if (address == thumbnailUrl("v1")) null else ColorImage(width = 320, height = 180) }
        showWizard(queue = listOf(rookEndgames, rookEndgames.copy(videoId = "v2")), pickedFamily = WorkoutFamily.Endurance)
        compose.onNodeWithText("Next").performScrollTo().performClick()
        compose.waitForIdle()

        val rows = compose.onAllNodes(hasText("Rook endgames") and hasText("25:00"))
        assertEquals(rows[1].getUnclippedBoundsInRoot().size, rows[0].getUnclippedBoundsInRoot().size)
    }

    @Test
    fun `a short queue warns on step 4 but Start ride, the last button, still starts the Workout`() {
        showWizard(listOf(rookEndgames))

        tap("Next")
        tap("Next")

        compose.onNodeWithText("Videos").assertIsDisplayed()
        compose.onNodeWithText("25:00 queued of a 30:00 ride").assertExists()
        compose.onNodeWithText("The queue is 5:00 shorter than the ride; the TV will stop before you do.").assertExists()
        compose.onNodeWithText("Rook endgames").assertExists()
        compose.onNodeWithText("TV: not found").assertExists()
        compose.onNodeWithText("Telemetry Overlay starts on the left").assertExists()
        compose.onAllNodes(hasClickAction()).onLast().assertTextEquals("Start ride")

        tap("Start ride")

        assertEquals(listOf<RidePlan>(RidePlan.Workout(WorkoutFamily.Endurance, 30, nudgeWatts = 0, shape = null)), started)
    }

    @Test
    fun `step 4's TV chip says how the TV Companion stands, and Start ride stays enabled whatever it says`() {
        showWizard(listOf(rookEndgames))
        tap("Free Ride")
        tap("Next")

        for ((status, permissionMissing, text) in listOf(
            Triple(TvStatus.NotFound, false, "TV: not found"),
            Triple(TvStatus.Connected, false, "TV: connected"),
            Triple(TvStatus.UpdateNeeded, false, "Update the TV Companion"),
            Triple(TvStatus.Connected, true, "TV needs the overlay permission"),
        )) {
            tvStatus = status
            tvPermissionMissing = permissionMissing
            compose.onNodeWithText(text).performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("Start ride").performScrollTo().assertIsEnabled()
        }
    }

    @Test
    fun `the TV Companion is checked only while step 4 is on screen`() {
        showWizard(listOf(rookEndgames))
        compose.waitForIdle()
        assertEquals(0, checksRunning, "step 1")
        tap("Free Ride")
        tap("Next")
        compose.waitForIdle()
        assertEquals(1, checksRunning, "step 4")

        tap("Add or change videos")
        compose.waitForIdle()
        assertEquals(0, checksRunning, "the queue builder")
        compose.onNodeWithText("Builder for null s: Done").performClick()
        compose.waitForIdle()
        assertEquals(1, checksRunning, "back on step 4")

        compose.onNodeWithContentDescription("Back").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(0, checksRunning, "back on step 1")
        tap("Next")
        tap("Start ride")
        compose.waitForIdle()
        assertEquals(0, checksRunning, "after Start ride")
    }

    @Test
    fun `Add or change videos opens the builder for the ride's length, and Done returns to step 4`() {
        showWizard(emptyList())
        tap("Next")
        tap("Next")

        tap("Add or change videos")
        compose.onNodeWithText("Builder for 1800 s: Done").performClick()

        assertEquals(false, builderOpen)
        compose.onNodeWithText("Videos").assertIsDisplayed()
        compose.onNodeWithText("No videos queued yet.").assertExists()
    }

    @Test
    fun `Free Ride goes straight to step 4, where its queue has no ride length to fall short of`() {
        showWizard(listOf(rookEndgames))

        tap("Free Ride")
        tap("Next")

        compose.onNodeWithText("25:00 queued").assertExists()
        assertEquals(0, compose.onAllNodesWithText("shorter than the ride", substring = true).fetchSemanticsNodes().size)
        tap("Start ride")
        assertEquals(listOf<RidePlan>(RidePlan.FreeRide), started)
    }

    @Test
    fun `the History icon and the Start Prompt both open History`() {
        showWizard(emptyList())

        compose.onNodeWithContentDescription("Open History").performClick()
        compose.onNodeWithText("This week").performScrollTo().performClick()

        assertEquals(2, historyOpened)
    }

    @Test
    fun `a family picked from History opens the wizard past step 1 with that family`() {
        showWizard(emptyList(), pickedFamily = WorkoutFamily.Hills)

        compose.onNodeWithText("Choose a shape").assertIsDisplayed()
        compose.onNodeWithText("Hills").assertIsDisplayed()
    }

    @Test
    fun `first use on the real source tells the rider to turn off Auto Connect HR, and Start waits for the bike`() {
        bike = BikeStatus.Searching
        showWizard(queue = emptyList())

        compose.onNodeWithText("Auto Connect HR", substring = true).performScrollTo().assertIsDisplayed()
        tap("Free Ride")
        tap("Next")
        compose.onNodeWithText("Start ride").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Connect the bike to start", substring = true).performScrollTo().assertIsDisplayed()

        bike = BikeStatus.Connected(ICSE)
        compose.onNodeWithText("Start ride").performScrollTo().assertIsEnabled().performClick()
        assertEquals(listOf<RidePlan>(RidePlan.FreeRide), started)
    }

    @Test
    fun `the Auto Connect HR setup stays up once the bike connects, until the rider says it is done`() {
        bike = BikeStatus.Connected(ICSE)
        showWizard(queue = emptyList())

        compose.onNodeWithText("Auto Connect HR", substring = true).performScrollTo().assertIsDisplayed()
        tap("Done: it's off")

        assertTrue(bikeSetupDone)
        compose.onAllNodesWithText("Auto Connect HR", substring = true).assertCountEquals(0)
    }

    @Test
    fun `a bike in proprietary-only mode asks the rider to power-cycle it and check Auto Connect HR`() {
        bike = BikeStatus.ProprietaryOnly(ICSE)
        bikeSetupDone = true
        showWizard(queue = emptyList())

        compose.onNodeWithText("Power-cycle the bike", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Auto Connect HR", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `without the Bluetooth permission the rider can allow it from the wizard`() {
        bike = BikeStatus.PermissionNeeded
        showWizard(queue = emptyList())

        tap("Allow Bluetooth")

        assertEquals(1, bluetoothAsked)
    }

    @Test
    fun `a simulated source warns on steps 1 and 4 that the bike isn't read, and still starts without one`() {
        source = TelemetrySourceChoice.Simulated
        showWizard(queue = emptyList())

        compose.onNodeWithText(SIMULATED_WARNING).performScrollTo().assertIsDisplayed()
        compose.onAllNodesWithText("Auto Connect HR", substring = true).assertCountEquals(0)
        tap("Free Ride")
        tap("Next")

        compose.onNodeWithText(SIMULATED_WARNING).performScrollTo().assertIsDisplayed()
        compose.onAllNodesWithText("Connect the bike", substring = true).assertCountEquals(0)
        compose.onNodeWithText("Start ride").performScrollTo().assertIsEnabled().performClick()
        assertEquals(listOf<RidePlan>(RidePlan.FreeRide), started)
    }

    @Test
    fun `a replay source warns on steps 1 and 4 that a recorded ride is being replayed`() {
        source = TelemetrySourceChoice.Replay(rideId = 7)
        showWizard(queue = emptyList())

        compose.onNodeWithText(REPLAY_WARNING).performScrollTo().assertIsDisplayed()
        tap("Free Ride")
        tap("Next")
        compose.onNodeWithText(REPLAY_WARNING).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `the real source shows no Sandbox warning on either step`() {
        bike = BikeStatus.Connected(ICSE)
        showWizard(queue = emptyList())

        compose.onAllNodesWithText("Use the real bike").assertCountEquals(0)
        tap("Free Ride")
        tap("Next")
        compose.onAllNodesWithText("Use the real bike").assertCountEquals(0)
    }

    @Test
    fun `Use the real bike on step 1 asks for the real source, and the card goes once it is chosen`() {
        source = TelemetrySourceChoice.Simulated
        showWizard(queue = emptyList())

        tap("Use the real bike")
        assertEquals(1, realBikeAsked)

        source = TelemetrySourceChoice.Real
        compose.onAllNodesWithText(SIMULATED_WARNING).assertCountEquals(0)
    }

    @Test
    fun `Use the real bike on step 4 goes back to step 1, where the bike is set up`() {
        source = TelemetrySourceChoice.Replay(rideId = 7)
        showWizard(queue = emptyList())
        tap("Free Ride")
        tap("Next")

        tap("Use the real bike")
        assertEquals(1, realBikeAsked)
        source = TelemetrySourceChoice.Real
        bike = BikeStatus.PermissionNeeded

        compose.onNodeWithText("Choose a ride").assertIsDisplayed()
        compose.onNodeWithText("Auto Connect HR", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Allow Bluetooth").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `Use the real bike drops what was picked on the Sandbox for the real history's suggestion`() {
        source = TelemetrySourceChoice.Simulated
        showWizard(queue = emptyList())
        tap("Variance")

        tap("Use the real bike")
        source = TelemetrySourceChoice.Real
        // The real history's week arrives after the choice does.
        suggestedFamily = WorkoutFamily.Hills
        bike = BikeStatus.Connected(ICSE)
        tap("Next")

        compose.onNodeWithText("Hills").assertIsDisplayed()
        compose.onNodeWithText("Choose a shape").assertIsDisplayed()
    }

    @Test
    fun `while the source is changing, neither Use the real bike nor Start ride can be tapped`() {
        source = TelemetrySourceChoice.Simulated
        switchingSource = true
        showWizard(queue = emptyList())

        compose.onNodeWithText("Use the real bike").performScrollTo().assertIsNotEnabled()
        tap("Free Ride")
        tap("Next")
        compose.onNodeWithText("Use the real bike").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Start ride").performScrollTo().assertIsNotEnabled()
    }

    @Test
    fun `once Start ride is tapped, Use the real bike can't be`() {
        source = TelemetrySourceChoice.Simulated
        showWizard(queue = emptyList())
        tap("Free Ride")
        tap("Next")

        tap("Start ride")

        compose.onNodeWithText("Use the real bike").performScrollTo().assertIsNotEnabled()
    }

    @Test
    fun `the HR Strap shows its battery once connected, and Start never waits for it`() {
        bike = BikeStatus.Connected(ICSE)
        strap = StrapStatus.Searching
        bikeSetupDone = true
        showWizard(queue = emptyList())
        tap("Free Ride")
        tap("Next")

        compose.onNodeWithText("Looking for your HR Strap", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Start ride").performScrollTo().assertIsEnabled()

        strap = StrapStatus.Connected(R_PLUS, batteryPercent = 82)
        compose.onNodeWithText("HR Strap connected · 82%").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `an HR Strap that can't be found says so, and Start never waits for it`() {
        bike = BikeStatus.Connected(ICSE)
        strap = StrapStatus.NotFound(R_PLUS)
        bikeSetupDone = true
        showWizard(queue = emptyList())
        tap("Free Ride")
        tap("Next")

        compose.onNodeWithText("Can't find your HR Strap. Check it's on and being worn. Still looking…")
            .performScrollTo()
            .assertIsDisplayed()
        compose.onNodeWithText("Start ride").performScrollTo().assertIsEnabled()
    }

    @Test
    fun `a connected HR Strap whose battery is unknown shows no percentage`() {
        bike = BikeStatus.Connected(ICSE)
        strap = StrapStatus.Connected(R_PLUS, batteryPercent = null)
        bikeSetupDone = true
        showWizard(queue = emptyList())
        tap("Free Ride")
        tap("Next")

        compose.onNodeWithText("HR Strap connected").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `without the Bluetooth permission the strap says heart rate will show a dash`() {
        bike = BikeStatus.Connected(ICSE)
        strap = StrapStatus.PermissionNeeded
        bikeSetupDone = true
        showWizard(queue = emptyList())
        tap("Free Ride")
        tap("Next")

        compose.onNodeWithText("No HR Strap: HR shows —", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Start ride").performScrollTo().assertIsEnabled()
    }

    @Test
    fun `a Sandbox source shows no HR Strap`() {
        source = TelemetrySourceChoice.Simulated
        showWizard(queue = emptyList())
        tap("Free Ride")
        tap("Next")

        compose.onAllNodesWithText("HR Strap", substring = true).assertCountEquals(0)
    }

    private companion object {
        const val SIMULATED_WARNING = "Simulated ride: your bike isn't being read, and this ride won't be in your history."
        const val REPLAY_WARNING = "Replaying a recorded ride: your bike isn't being read, and this ride won't be in your history."
        val R_PLUS = RememberedStrap("E8:11:22:33:44:55", "R+2.0 2204")
        val ICSE = RememberedBike("C4:7F:51:00:12:34", "ICSE")
    }
}
