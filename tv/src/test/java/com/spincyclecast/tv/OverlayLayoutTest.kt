package com.spincyclecast.tv

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.DpRect
import com.spincyclecast.shared.CurrentStep
import com.spincyclecast.shared.Fit
import com.spincyclecast.shared.HubMessage
import com.spincyclecast.shared.NextStep
import com.spincyclecast.shared.OverlaySide
import com.spincyclecast.shared.OverlayStep
import com.spincyclecast.shared.RpmBand
import com.spincyclecast.shared.WattRange
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Every line of the Telemetry Overlay's tiles reads whole, drawn at the size [OverlayWindow] gives it. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// A 1080p Google TV: 960 × 540 dp.
@Config(qualifiers = "en-rUS-w960dp-h540dp-land-xhdpi")
class OverlayLayoutTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `a strip shows its five tiles, each at its size`() {
        draw(OverlaySide.Right, previewSteps, previewFrame)

        assertReadsWhole(
            "0:45", "Knob", "32", "Interval 2/6", "22:45 left",
            "Next: Recovery", "112–133 W · 1:00",
            "198", "W",
            "101", "rpm", "99", "106",
            "151", "bpm", "82 calories",
        )
        assertEquals(listOf(64, 48, 222, 84, 58), tiles().map { (it.bottom - it.top).value.roundToInt() })
    }

    @Test
    fun `a band shows the same tiles, with the next step after the Watts Guide`() {
        draw(OverlaySide.Bottom, previewSteps, previewFrame)

        assertReadsWhole(
            "0:45", "Interval 2/6", "22:45 left", "Knob 32",
            "198", "W",
            "Next:", "Recovery", "112–133 W", "1:00",
            "101", "rpm", "99", "106",
            "151", "bpm", "82 calories",
        )
        assertEquals(listOf(136, 402, 106, 118, 118), tiles().map { (it.right - it.left).value.roundToInt() })
        val next = compose.onNodeWithTag(NEXT_TILE).getUnclippedBoundsInRoot()
        assertTrue(next.left > compose.onNodeWithTag(WATTS_TILE).getUnclippedBoundsInRoot().right)
    }

    @Test
    fun `a strip reads whole at its fullest, paused and in Signal Lost`() {
        draw(OverlaySide.Right, steps, fullestLost)

        assertReadsWhole(
            "48:12", "Knob", "--", "Recovery 8/8", "Paused",
            "Next: Cool-down", "468–513 W · 47:00",
            "--", "W",
            "--", "rpm", "100", "115",
            "--", "bpm", "1888 calories",
        )
    }

    @Test
    fun `a band reads whole at its fullest, paused and in Signal Lost`() {
        draw(OverlaySide.Bottom, steps, fullestLost)

        assertReadsWhole(
            "48:12", "Recovery 8/8", "Paused", "Knob --",
            "--", "W",
            "Next:", "Cool-down", "468–513 W", "47:00",
            "--", "rpm", "100", "115",
            "--", "bpm", "1888 calories",
        )
    }

    @Test
    fun `a strip reads whole at its fullest, with a knob change and three-digit numbers`() {
        draw(OverlaySide.Left, steps, fullestLive)

        assertReadsWhole(
            "48:12", "Knob", "88 → 100", "Recovery 8/8", "59:59 left",
            "Next: Cool-down", "468–513 W · 47:00",
            "888", "W",
            "120", "rpm", "100", "115",
            "188", "bpm", "1888 calories",
        )
    }

    @Test
    fun `a band reads whole at its fullest, with a knob change and three-digit numbers`() {
        draw(OverlaySide.Top, steps, fullestLive)

        assertReadsWhole(
            "48:12", "Recovery 8/8", "59:59 left", "Knob 88 → 100",
            "888", "W",
            "Next:", "Cool-down", "468–513 W", "47:00",
            "120", "rpm", "100", "115",
            "188", "bpm", "1888 calories",
        )
    }

    @Test
    fun `the first second of the longest Workout reads whole`() {
        val start = fullestLive.copy(step = CurrentStep("Warm-up 1/2", secondsLeft = 120), knobFit = null, remainingSeconds = 3600)
        var side by mutableStateOf(OverlaySide.Right)
        compose.setContent { Overlay(side, steps, start) }

        assertShows("Warm-up 1/2", "1:00:00 left")
        side = OverlaySide.Bottom
        assertShows("Warm-up 1/2", "1:00:00 left")
    }

    @Test
    fun `the last step is followed by the finish, with no watts or length`() {
        var side by mutableStateOf(OverlaySide.Right)
        val last = previewFrame.copy(nextStep = null)
        compose.setContent { Overlay(side, previewSteps, last) }

        assertReadsWhole(
            "0:45", "Knob", "32", "Interval 2/6", "22:45 left", "Next: Finish", "198", "W",
            "101", "rpm", "99", "106", "151", "bpm", "82 calories",
        )
        side = OverlaySide.Bottom
        assertReadsWhole(
            "0:45", "Interval 2/6", "22:45 left", "Knob 32", "Next:", "Finish", "198", "W",
            "101", "rpm", "99", "106", "151", "bpm", "82 calories",
        )
    }

    @Test
    fun `the knob shows a change only while it needs turning`() {
        var frame by mutableStateOf(previewFrame.copy(knob = 34, knobHint = 38, knobFit = Fit.In))
        compose.setContent { Overlay(OverlaySide.Bottom, previewSteps, frame) }

        assertShows("Knob 34")
        frame = frame.copy(knobFit = Fit.Under)
        assertShows("Knob 34 → 38")
        frame = frame.copy(knob = 41, knobFit = Fit.Over)
        assertShows("Knob 41 → 38")
    }

    @Test
    fun `a strip reads whole on a Free Ride past an hour, its tiles no bigger than usual`() {
        draw(OverlaySide.Right, emptyList(), freeRide)

        assertReadsWhole("1:23:45", "Paused", "Free Ride", "Knob 100", "888", "W", "120", "rpm", "188", "bpm", "0 calories")
        assertEquals(listOf(64, 50, 84, 58), tiles().map { (it.bottom - it.top).value.roundToInt() })
    }

    @Test
    fun `a band reads whole on a Free Ride past an hour, its tiles no bigger than usual`() {
        draw(OverlaySide.Bottom, emptyList(), freeRide)

        assertReadsWhole("1:23:45", "Paused", "Free Ride", "Knob 100", "888", "W", "120", "rpm", "188", "bpm", "0 calories")
        assertEquals(listOf(136, 106, 118, 118), tiles().map { (it.right - it.left).value.roundToInt() })
    }

    @Test
    fun `a strip reads whole once the Workout's steps are done`() {
        draw(OverlaySide.Right, steps, workoutDone)

        assertReadsWhole("1:00:00", "Paused", "Workout complete", "Knob 100", "--", "W", "--", "rpm", "--", "bpm", "0 calories")
    }

    @Test
    fun `a band reads whole once the Workout's steps are done`() {
        draw(OverlaySide.Bottom, steps, workoutDone)

        assertReadsWhole("1:00:00", "Paused", "Workout complete", "Knob 100", "--", "W", "--", "rpm", "--", "bpm", "0 calories")
    }

    private fun draw(side: OverlaySide, steps: List<OverlayStep>, frame: HubMessage.OverlayFrame) =
        compose.setContent { Overlay(side, steps, frame) }

    @Composable
    private fun Overlay(side: OverlaySide, steps: List<OverlayStep>, frame: HubMessage.OverlayFrame) {
        Box(Modifier.fillMaxSize()) {
            TelemetryCards(TelemetryOverlay.Showing(side, steps, frame), Modifier.overlayWindowSize(side))
        }
    }

    /** Where each tile is, in the order they are stacked or lined up. */
    private fun tiles(): List<DpRect> = compose.onAllNodesWithTag(CARD).let { nodes ->
        List(nodes.fetchSemanticsNodes().size) { nodes[it].getUnclippedBoundsInRoot() }
    }

    /** Among the overlay's lines are [lines], and every line reads whole. */
    private fun assertShows(vararg lines: String) {
        val shown = linesReadingWhole()
        assertEquals(lines.toList(), lines.filter { it in shown }, "of $shown")
    }

    /** The overlay shows exactly [lines], none of them clipped or truncated. */
    private fun assertReadsWhole(vararg lines: String) = assertEquals(lines.sorted(), linesReadingWhole().sorted())

    /** The overlay's lines, having checked none is clipped or truncated. */
    private fun linesReadingWhole(): List<String> {
        compose.waitForIdle()
        val texts = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text)).fetchSemanticsNodes()
        val shown = texts.map { node -> node.config[SemanticsProperties.Text].joinToString { it.text } }
        val overlayBounds = compose.onRoot().fetchSemanticsNode().boundsInRoot
        val cut = texts.zip(shown).filter { (node, _) ->
            val results = mutableListOf<TextLayoutResult>()
            node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(results)
            val layout = results.single()
            // Not hasVisualOverflow: this result lays the paragraph out at the widest allowed, so its width always "overflows".
            val truncated = layout.didOverflowHeight ||
                (0 until layout.lineCount).any { layout.isLineEllipsized(it) || layout.getLineRight(it) > layout.size.width + 1 }
            // boundsInRoot is clipped to what shows, so a line hanging off an edge comes out smaller than its size.
            val bounds = node.boundsInRoot
            val offScreen = bounds.width < node.size.width || bounds.height < node.size.height || !overlayBounds.overlaps(bounds)
            truncated || offScreen
        }
        assertEquals(emptyList(), cut.map { (_, text) -> text })
        return shown
    }

    private val steps = listOf(
        OverlayStep(0, 480, WattRange(80, 95)),
        OverlayStep(480, 600, WattRange(288, 318)),
        OverlayStep(600, 3600, WattRange(468, 513)),
    )

    /** The longest step names, a five-character countdown with a knob change, and three-digit numbers. */
    private val fullestLive = HubMessage.OverlayFrame(
        watts = 888, wattsFit = Fit.Over, recentWatts = List(30) { 888 },
        step = CurrentStep("Recovery 8/8", secondsLeft = 2892),
        nextStep = NextStep("Cool-down", WattRange(468, 513), lengthSeconds = 2820),
        knob = 88, knobHint = 100, knobFit = Fit.Under,
        cadenceRpm = 120, cadenceBand = RpmBand(100, 115), cadenceFit = Fit.Over,
        heartRateBpm = 188, recentHeartRates = List(30) { 188 }, kcal = 1888, elapsedSeconds = 500, remainingSeconds = 3599,
    )

    /** The same, paused with both sources in Signal Lost. */
    private val fullestLost = fullestLive.copy(
        watts = null, wattsFit = null, recentWatts = List(30) { null }, knob = null, knobFit = null, cadenceRpm = null, cadenceFit = null,
        heartRateBpm = null, recentHeartRates = List(30) { null }, paused = true, bikeLost = true, heartRateLost = true,
    )

    private val freeRide = HubMessage.OverlayFrame(
        watts = 888, knob = 100, cadenceRpm = 120, heartRateBpm = 188, elapsedSeconds = 5025, paused = true,
    )

    private val workoutDone =
        HubMessage.OverlayFrame(knob = 100, elapsedSeconds = 3600, remainingSeconds = 0, paused = true, bikeLost = true, heartRateLost = true)
}
