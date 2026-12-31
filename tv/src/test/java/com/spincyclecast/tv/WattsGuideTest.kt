package com.spincyclecast.tv

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import com.spincyclecast.shared.OverlayStep
import com.spincyclecast.shared.WattRange
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals

/** Where the Watts Guide puts the steps, their labels and the rider. */
class WattsGuideTest {

    // 1 px a second along time, and 1 px a watt across 100 to 200 W.
    private val strip = GuideGeometry(Size(100f, 150f), upwards = true, scale = 100f..200f, edge = 0f)
    private val band = GuideGeometry(Size(150f, 100f), upwards = false, scale = 100f..200f, edge = 0f)

    private val steps = listOf(
        OverlayStep(0, 80, WattRange(110, 120)),
        OverlayStep(80, 160, WattRange(170, 190)),
        OverlayStep(160, 200, WattRange(110, 130)),
        OverlayStep(200, 600, WattRange(150, 160)),
    )

    @Test
    fun `the scale covers every step's band with a margin at each end`() {
        assertEquals(90f..210f, wattsScale(steps), "20 W past 110 and 190 W")
        assertEquals(50f..350f, wattsScale(listOf(OverlayStep(0, 9, WattRange(100, 120)), OverlayStep(9, 18, WattRange(280, 300)))))
    }

    @Test
    fun `in a strip steps come down from the top, with more watts further right`() {
        assertEquals(
            listOf(
                GuideBlock(Rect(10f, 140f, 20f, 150f), StepTime.Past, WattRange(110, 120)),
                GuideBlock(Rect(70f, 60f, 90f, 140f), StepTime.Current, WattRange(170, 190)),
                GuideBlock(Rect(10f, 20f, 30f, 60f), StepTime.Upcoming, WattRange(110, 130)),
                GuideBlock(Rect(50f, 0f, 60f, 20f), StepTime.Upcoming, WattRange(150, 160)),
            ),
            strip.blocks(steps, elapsed = 100).map { it.copy(area = it.area.rounded()) },
        )
    }

    @Test
    fun `in a band steps come in from the right, with more watts higher`() {
        assertEquals(
            listOf(
                GuideBlock(Rect(0f, 80f, 10f, 90f), StepTime.Past, WattRange(110, 120)),
                GuideBlock(Rect(10f, 10f, 90f, 30f), StepTime.Current, WattRange(170, 190)),
                GuideBlock(Rect(90f, 70f, 130f, 90f), StepTime.Upcoming, WattRange(110, 130)),
                GuideBlock(Rect(130f, 40f, 150f, 50f), StepTime.Upcoming, WattRange(150, 160)),
            ),
            band.blocks(steps, elapsed = 100).map { it.copy(area = it.area.rounded()) },
        )
    }

    @Test
    fun `a step is the current one from its first second, and nothing is drawn after the Workout's end`() {
        assertEquals(listOf(StepTime.Past, StepTime.Current, StepTime.Upcoming), strip.blocks(steps, elapsed = 80).map { it.time })
        assertEquals(listOf(Rect(50f, 110f, 60f, 150f)), strip.blocks(steps, elapsed = 590).map { it.area.rounded() })
        assertEquals(emptyList(), strip.blocks(steps, elapsed = 630))
    }

    @Test
    fun `the now line crosses the whole chart, and a step stops short of its neighbours along time only`() {
        assertEquals(Rect(0f, 119f, 100f, 121f), strip.nowLine(2f).rounded())
        assertEquals(Rect(29f, 0f, 31f, 100f), band.nowLine(2f).rounded())
        assertEquals(Rect(10f, 21f, 30f, 59f), strip.shortened(Rect(10f, 20f, 30f, 60f), gap = 2f))
        assertEquals(Rect(91f, 70f, 129f, 90f), band.shortened(Rect(90f, 70f, 130f, 90f), gap = 2f))
    }

    @Test
    fun `watts beyond the scale stop at its edge`() {
        assertEquals(Offset(0f, 120f), strip.at(0f, 40f).rounded())
        assertEquals(Offset(100f, 120f), strip.at(0f, 320f).rounded())
        assertEquals(Offset(30f, 100f), band.at(0f, 40f).rounded())
        assertEquals(Offset(30f, 0f), band.at(0f, 320f).rounded())
    }

    @Test
    fun `the scale stops short of the chart's sides, so the dot shows whole at either end`() {
        val guide = GuideGeometry(Size(100f, 150f), upwards = true, scale = 100f..200f, edge = 9f)

        assertEquals(9f, guide.at(0f, 0f).x)
        assertEquals(91f, guide.at(0f, 999f).x)
    }

    @Test
    fun `a step's label sits beside the part still to come, on the side with room`() {
        val (past, current, soon, later) = strip.blocks(steps, elapsed = 100)
        val label = Size(40f, 16f)

        assertEquals(null, strip.label(past, label, gap = 5f))
        assertEquals(Offset(25f, 82f), strip.label(current, label, gap = 5f), "between 60 and the now line at 120")
        assertEquals(Offset(35f, 32f), strip.label(soon, label, gap = 5f), "no room left of 10")
        assertEquals(Offset(5f, 2f), strip.label(later, label, gap = 5f))
    }

    @Test
    fun `a label that wouldn't fit whole is left out`() {
        val (_, current, soon, later) = strip.blocks(steps, elapsed = 100)
        assertEquals(null, strip.label(later, Size(40f, 21f), gap = 5f), "20 px of the step show")
        assertEquals(null, strip.label(current, Size(66f, 16f), gap = 5f), "65 px left of it, 10 right")
        assertEquals(null, strip.label(soon, Size(66f, 16f), gap = 5f))

        val inBand = band.blocks(steps, elapsed = 100)
        assertEquals(Offset(40f, 35f), band.label(inBand[1], Size(40f, 16f), gap = 5f), "below: 10 px above it")
        assertEquals(Offset(90f, 49f), band.label(inBand[2], Size(40f, 16f), gap = 5f))
        assertEquals(null, band.label(inBand[2], Size(41f, 16f), gap = 5f), "the step is 40 s long")
        assertEquals(null, band.label(inBand[3], Size(40f, 16f), gap = 5f), "20 s of it show")
    }

    @Test
    fun `the rider's line ends on the now line, with a gap for each second without a value`() {
        assertEquals(
            listOf(listOf(Offset(20f, 124f), Offset(30f, 123f)), listOf(Offset(50f, 121f), Offset(60f, 120f))),
            strip.trace(listOf(120, 130, null, 150, 160)).map { run -> run.map { it.rounded() } },
        )
        assertEquals(emptyList(), strip.trace(listOf(null, null)))
        assertEquals(emptyList(), strip.trace(emptyList()))
    }

    private fun GuideGeometry.label(block: GuideBlock, size: Size, gap: Float) = labelAt(block, size, gap)?.rounded()

    // To a tenth of a pixel, so float arithmetic's last digits don't matter.
    private fun Float.rounded() = (this * 10).roundToInt() / 10f
    private fun Offset.rounded() = Offset(x.rounded(), y.rounded())
    private fun Rect.rounded() = Rect(left.rounded(), top.rounded(), right.rounded(), bottom.rounded())
}
