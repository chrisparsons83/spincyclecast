package com.spincyclecast.hub

import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.assertTextEquals
import com.spincyclecast.hub.queue.QueuedVideo
import com.spincyclecast.hub.ride.RidePlan
import com.spincyclecast.hub.settings.DefaultLengths
import com.spincyclecast.hub.storage.WorkoutFamily
import com.spincyclecast.hub.workout.ShapeRotation
import com.spincyclecast.hub.workout.WeekStatus
import com.spincyclecast.hub.workout.WeeklyPlan
import com.spincyclecast.shared.OverlaySide
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.Test
import kotlin.test.assertEquals

/** The wizard as the rider taps through it, ending on step 4 (videos) with Start ride last. */
@RunWith(RobolectricTestRunner::class)
class WizardScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private val started = mutableListOf<RidePlan>()
    private var builderOpen by mutableStateOf(false)

    private var historyOpened = 0

    private fun showWizard(queue: List<QueuedVideo>, pickedFamily: WorkoutFamily? = null) {
        compose.setContent {
            MaterialTheme {
                WizardScreen(
                    steadyWatts = 150,
                    defaultLengths = DefaultLengths(enduranceMinutes = 30),
                    shapeRotation = ShapeRotation(emptyMap()),
                    weeklyPlan = WeeklyPlan(
                        suggestedFamily = WorkoutFamily.Endurance,
                        status = WeekStatus.OnPace,
                        ridesThisWeek = emptyList(),
                        daysLeft = 7,
                        possibleRides = 7,
                    ),
                    queue = queue,
                    overlaySide = OverlaySide.Left,
                    onStartRide = { started += it },
                    onOpenSettings = {},
                    onOpenDebugSettings = {},
                    onOpenHistory = { historyOpened++ },
                    pickedFamily = pickedFamily,
                    queueBuilder = { rideLengthSeconds, onDone ->
                        builderOpen = true
                        Button(onClick = { builderOpen = false; onDone() }) { Text("Builder for $rideLengthSeconds s: Done") }
                    },
                )
            }
        }
    }

    private fun tap(text: String) = compose.onNodeWithText(text).performScrollTo().performClick()

    private val rookEndgames = QueuedVideo("v1", "Rook endgames", "Chess Club", 25 * 60, live = false, fallbackChannel = false)

    @Test
    fun `a short queue warns on step 4 but Start ride, the last button, still starts the Workout`() {
        showWizard(listOf(rookEndgames))

        tap("Next")
        tap("Next")

        compose.onNodeWithText("Videos").assertIsDisplayed()
        compose.onNodeWithText("25:00 queued of a 30:00 ride").assertExists()
        compose.onNodeWithText("The queue is 5:00 shorter than the ride; the TV will stop before you do.").assertExists()
        compose.onNodeWithText("Rook endgames").assertExists()
        compose.onNodeWithText("TV not connected").assertExists()
        compose.onNodeWithText("Telemetry Overlay starts on the left").assertExists()
        compose.onAllNodes(hasClickAction()).onLast().assertTextEquals("Start ride")

        tap("Start ride")

        assertEquals(listOf<RidePlan>(RidePlan.Workout(WorkoutFamily.Endurance, 30, nudgeWatts = 0, shape = null)), started)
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
}
