package com.spincyclecast.tv

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.spincyclecast.shared.HubMessage
import com.spincyclecast.shared.RpmBand
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Where the cadence gauge's needle points, from 0 at the arc's left end through 0.5 straight up to 1 at its right. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-rUS-w960dp-h540dp-land-xhdpi")
class CadenceGaugeTest {

    @get:Rule
    val compose = createComposeRule()

    private var frame by mutableStateOf(HubMessage.OverlayFrame())

    @Test
    fun `the middle of the Cadence Band is straight up, for a low band and a high one`() {
        assertEquals(0.5f, gaugePosition(68, RpmBand(61, 75)))
        assertEquals(0.51f, gaugePosition(68, RpmBand(60, 75)), 0.001f, "half an rpm over the middle, 67.5")
        assertEquals(0.51f, gaugePosition(98, RpmBand(90, 105)), 0.001f)
        assertEquals(0.35f, gaugePosition(90, RpmBand(90, 105)), 0.001f, "7.5 of 25 rpm left of the middle")
    }

    @Test
    fun `cadence past both ends of the arc stops the needle there`() {
        assertEquals(0f, gaugePosition(72, RpmBand(90, 105)))
        assertEquals(1f, gaugePosition(123, RpmBand(90, 105)))
        assertEquals(0f, gaugePosition(0, band = null))
        assertEquals(1f, gaugePosition(140, band = null))
    }

    @Test
    fun `with no Cadence Band the arc runs from 50 to 110 rpm`() {
        assertEquals(0f, gaugePosition(50, band = null))
        assertEquals(0.5f, gaugePosition(80, band = null))
        assertEquals(1f, gaugePosition(110, band = null))
    }

    @Test
    fun `at a step change the needle swings to its new place in half a second, while the numbers change at once`() {
        draw(HubMessage.OverlayFrame(cadenceRpm = 98, cadenceBand = RpmBand(91, 105)))
        assertEquals(0.5f, needle())

        compose.mainClock.autoAdvance = false
        change(HubMessage.OverlayFrame(cadenceRpm = 97, cadenceBand = RpmBand(60, 75)))
        listOf("97", "60", "75").forEach { compose.onNodeWithText(it).assertIsDisplayed() }
        assertTrue(needle() < 0.6f, "still near where it was: ${needle()}")

        compose.mainClock.advanceTimeBy(250)
        assertTrue(needle() in 0.6f..0.99f, "on its way: ${needle()}")
        compose.mainClock.advanceTimeBy(300)
        assertEquals(1f, needle(), "97 is 29.5 rpm over the middle of 60 to 75")
    }

    @Test
    fun `with no cadence the needle goes, and it comes back in place without a swing`() {
        draw(HubMessage.OverlayFrame(cadenceRpm = 73, cadenceBand = RpmBand(91, 105)))
        assertEquals(0f, needle())
        frame = frame.copy(cadenceRpm = null, bikeLost = true)
        compose.onNodeWithTag(NEEDLE).assertDoesNotExist()
        compose.onNodeWithText("--").assertIsDisplayed()

        compose.mainClock.autoAdvance = false
        change(frame.copy(cadenceRpm = 98, bikeLost = false))

        assertEquals(0.5f, needle())
    }

    @Test
    fun `the numbers of a band a few rpm wide stay apart, above the arc`() {
        draw(HubMessage.OverlayFrame(cadenceRpm = 101, cadenceBand = RpmBand(100, 102)))

        val low = compose.onNodeWithText("100").getUnclippedBoundsInRoot()
        val high = compose.onNodeWithText("102").getUnclippedBoundsInRoot()
        assertTrue(high.left - low.right >= 4.dp, "$low and $high")
        // The needle's tip reaches 3 dp past the 45 dp arc, whose centre is 16 dp from the gauge's foot.
        val gauge = compose.onNodeWithTag(NEEDLE).getUnclippedBoundsInRoot()
        assertTrue(low.bottom <= gauge.bottom - 16.dp - 48.dp, "$low is clear of the needle in $gauge")
    }

    @Test
    fun `a band whose two ends round to the same rpm still shows a number each side`() {
        draw(HubMessage.OverlayFrame(cadenceRpm = 98, cadenceBand = RpmBand(101, 101)))

        val ends = compose.onAllNodesWithText("101")
        val (left, right) = List(2) { ends[it].getUnclippedBoundsInRoot() }.sortedBy { it.left }
        assertTrue(right.left - left.right >= 4.dp, "$left and $right")
    }

    private fun draw(first: HubMessage.OverlayFrame) {
        frame = first
        compose.setContent { CadenceGauge(frame, radius = 45.dp, onSolidFill = false) }
    }

    /** Shows [next] and lets it be drawn, with the test clock stopped. */
    private fun change(next: HubMessage.OverlayFrame) {
        compose.runOnUiThread {
            frame = next
            Snapshot.sendApplyNotifications()
        }
        repeat(2) { compose.mainClock.advanceTimeByFrame() }
    }

    private fun needle(): Float =
        compose.onNodeWithTag(NEEDLE).fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current
}
