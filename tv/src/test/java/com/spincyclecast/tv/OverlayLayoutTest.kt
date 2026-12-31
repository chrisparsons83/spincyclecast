package com.spincyclecast.tv

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import com.spincyclecast.shared.CurrentStep
import com.spincyclecast.shared.HubMessage
import com.spincyclecast.shared.NextStep
import com.spincyclecast.shared.OverlaySide
import com.spincyclecast.shared.OverlayStep
import com.spincyclecast.shared.RpmRange
import com.spincyclecast.shared.WattRange
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Every line of the Telemetry Overlay's cards reads whole, drawn at the size [OverlayWindow] gives it. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// A 1080p Google TV: 960 × 540 dp.
@Config(qualifiers = "en-rUS-w960dp-h540dp-land-xhdpi")
class OverlayLayoutTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `a strip reads whole at its fullest, with the long lines split`() {
        draw(OverlaySide.Right, steps, worstCase)

        assertReadsWhole(
            "Paused", "47:00", "Recovery 8/8", "288–318 W", "Next: Interval 8/8", "468–513 W · 47:00", "1:23:45 · 1:12:30 left",
            "--", "W", "288–318 W", "avg 288 W",
            "R--", "≈ R100", "-- rpm", "@ 110",
            "188", "bpm", "1888 kcal",
        )
        compose.onNodeWithTag(MINI_PROFILE).assertHeightIsAtLeast(8.dp)
    }

    @Test
    fun `a band reads whole at its fullest, with each long line unbroken`() {
        draw(OverlaySide.Bottom, steps, worstCase)

        assertReadsWhole(
            "Paused", "47:00", "Recovery 8/8 · 288–318 W", "Next: Interval 8/8 · 468–513 W · 47:00", "1:23:45 · 1:12:30 left",
            "--", "W", "288–318 W", "avg 288 W",
            "R--", "≈ R100", "-- rpm", "@ 110",
            "188", "bpm", "1888 kcal",
        )
        compose.onNodeWithTag(MINI_PROFILE).assertHeightIsAtLeast(8.dp)
    }

    @Test
    fun `a strip reads whole with the bike's widest numbers, and room for the full profile`() {
        draw(OverlaySide.Left, steps, liveBike)

        assertReadsWhole(
            "0:08", "Recovery 8/8", "288–318 W", "Next: Cool-down", "80–95 W · 5:00", "13:15 · 5:45 left",
            "888", "W", "288–318 W", "avg 288 W",
            "R100", "≈ R100", "120 rpm", "@ 110",
            "188", "bpm", "1888 kcal",
        )
        compose.onNodeWithTag(MINI_PROFILE).assertHeightIsEqualTo(40.dp)
    }

    @Test
    fun `a band reads whole with the bike's widest numbers`() {
        draw(OverlaySide.Top, steps, liveBike)

        assertReadsWhole(
            "0:08", "Recovery 8/8 · 288–318 W", "Next: Cool-down · 80–95 W · 5:00", "13:15 · 5:45 left",
            "888", "W", "288–318 W", "avg 288 W",
            "R100", "≈ R100", "120 rpm", "@ 110",
            "188", "bpm", "1888 kcal",
        )
    }

    @Test
    fun `a strip reads whole with a matched step's widest Cadence Band`() {
        draw(OverlaySide.Right, steps, matchedStep)

        assertReadsWhole(
            "0:08", "Recovery 8/8", "288–318 W", "Next: Cool-down", "80–95 W · 5:00", "13:15 · 5:45 left",
            "888", "W", "288–318 W", "avg 288 W",
            "R100", "120 rpm", "@ 100–110",
            "188", "bpm", "1888 kcal",
        )
    }

    @Test
    fun `a band reads whole with a matched step's widest Cadence Band`() {
        draw(OverlaySide.Bottom, steps, matchedStep)

        assertReadsWhole(
            "0:08", "Recovery 8/8 · 288–318 W", "Next: Cool-down · 80–95 W · 5:00", "13:15 · 5:45 left",
            "888", "W", "288–318 W", "avg 288 W",
            "R100", "120 rpm", "@ 100–110",
            "188", "bpm", "1888 kcal",
        )
    }

    @Test
    fun `a band's profile grows into the next step's line on the last step, to 40 dp at most`() {
        draw(OverlaySide.Bottom, steps, liveBike.copy(nextStep = null))

        compose.onNodeWithTag(MINI_PROFILE).assertHeightIsAtLeast(20.dp)
        val height = compose.onNodeWithTag(MINI_PROFILE).getUnclippedBoundsInRoot().height
        assertTrue(height <= 40.dp, "the profile is $height tall")
    }

    @Test
    fun `a strip reads whole on a Free Ride past an hour`() {
        draw(OverlaySide.Right, emptyList(), freeRide)

        assertReadsWhole("Paused", "1:23:45", "--", "W", "avg -- W", "R--", "-- rpm", "--", "bpm", "0 kcal")
    }

    @Test
    fun `a band reads whole on a Free Ride past an hour`() {
        draw(OverlaySide.Bottom, emptyList(), freeRide)

        assertReadsWhole("Paused", "1:23:45", "--", "W", "avg -- W", "R--", "-- rpm", "--", "bpm", "0 kcal")
    }

    @Test
    fun `a strip reads whole once the Workout's steps are done`() {
        draw(OverlaySide.Right, steps, workoutDone)

        assertReadsWhole("Paused", "1:23:45", "Workout complete", "0:00 left", "--", "W", "avg -- W", "R--", "-- rpm", "--", "bpm", "0 kcal")
        compose.onNodeWithTag(MINI_PROFILE).assertHeightIsAtLeast(8.dp)
    }

    @Test
    fun `a band reads whole once the Workout's steps are done`() {
        draw(OverlaySide.Bottom, steps, workoutDone)

        assertReadsWhole("Paused", "1:23:45", "Workout complete", "0:00 left", "--", "W", "avg -- W", "R--", "-- rpm", "--", "bpm", "0 kcal")
        compose.onNodeWithTag(MINI_PROFILE).assertHeightIsAtLeast(8.dp)
    }

    private fun draw(side: OverlaySide, steps: List<OverlayStep>, frame: HubMessage.OverlayFrame) {
        compose.setContent {
            Box(Modifier.fillMaxSize()) {
                TelemetryCards(TelemetryOverlay.Showing(side, steps, frame), Modifier.overlayWindowSize(side))
            }
        }
    }

    /** The overlay shows exactly [lines], none of them clipped or truncated. */
    private fun assertReadsWhole(vararg lines: String) {
        compose.waitForIdle()
        val texts = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text)).fetchSemanticsNodes()
        val shown = texts.map { node -> node.config[SemanticsProperties.Text].joinToString { it.text } }
        assertEquals(lines.sorted(), shown.sorted())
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
    }

    private val steps = listOf(
        OverlayStep(0, 480, WattRange(80, 95), 0xFF3B7DD8.toInt()),
        OverlayStep(480, 600, WattRange(160, 175), 0xFFD9443A.toInt()),
        OverlayStep(600, 900, WattRange(80, 95), 0xFF3B7DD8.toInt()),
    )

    /** Paused, the bike in Signal Lost, the longest step names, three-digit bands and h:mm:ss clocks. */
    private val worstCase = HubMessage.OverlayFrame(
        averageWatts = 288,
        step = CurrentStep("Recovery 8/8", index = 1, WattRange(288, 318), secondsLeft = 2820),
        nextStep = NextStep("Interval 8/8", WattRange(468, 513), lengthSeconds = 2820),
        knobHint = 100, cadenceHintRpm = 110,
        heartRateBpm = 188, kcal = 1888, elapsedSeconds = 5025, remainingSeconds = 4350,
        paused = true, bikeLost = true,
    )

    private val liveBike = HubMessage.OverlayFrame(
        watts = 888, averageWatts = 288,
        step = CurrentStep("Recovery 8/8", index = 1, WattRange(288, 318), secondsLeft = 8),
        nextStep = NextStep("Cool-down", WattRange(80, 95), lengthSeconds = 300),
        knob = 100, knobHint = 100, cadenceRpm = 120, cadenceHintRpm = 110,
        heartRateBpm = 188, kcal = 1888, elapsedSeconds = 795, remainingSeconds = 345,
    )

    /** A matched step: a Cadence Band, and never a knob hint. */
    private val matchedStep = liveBike.copy(knobHint = null, cadenceHintRpm = null, cadenceRange = RpmRange(100, 110))

    private val freeRide = HubMessage.OverlayFrame(elapsedSeconds = 5025, paused = true, bikeLost = true, heartRateLost = true)

    private val workoutDone = freeRide.copy(remainingSeconds = 0)
}
