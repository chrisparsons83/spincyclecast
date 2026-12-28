package com.spincyclecast.design

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Every pair #84 lists, and the Telemetry Overlay's banner and step-profile
 * pairs, stay readable by the WCAG contrast ratio however the palette is
 * retuned. Translucent colours are composited over what they sit on.
 */
class PaletteContrastTest {
    /**
     * A glass card at its lightest, where it is hardest to read on: its top
     * sheen over its tint, over the centre of each glow and over the bare base.
     */
    private val glassCards = listOf(Palette.Glow1, Palette.Glow2, Color.Transparent).map { glow ->
        val backdrop = glow.compositeOver(Palette.BaseSecondStop)
        Palette.GlassSheenTop.compositeOver(Palette.GlassTint.compositeOver(backdrop))
    }

    @Test
    fun `text reads on the base and on a glass card`() {
        for (background in listOf(Palette.Base) + glassCards) {
            assertContrast("text primary", Palette.TextPrimary, background, TEXT)
            assertContrast("text secondary", Palette.TextSecondary, background, TEXT)
            assertContrast("accent text", Palette.AccentText, background, TEXT)
            assertContrast("lost text", Palette.LostText, background, TEXT)
        }
    }

    @Test
    fun `family, band, highlight and lost colours stand out on a glass card`() {
        val colours = mapOf(
            "Endurance" to Palette.Endurance,
            "Intervals" to Palette.Intervals,
            "Hills" to Palette.Hills,
            "Variance" to Palette.Variance,
            "under the band" to Palette.BandUnder,
            "in the band" to Palette.BandIn,
            "over the band" to Palette.BandOver,
            "highlight" to Palette.Highlight,
            "lost" to Palette.Lost,
        )
        for (glassCard in glassCards) {
            for ((name, colour) in colours) assertContrast(name, colour, glassCard, GRAPHIC)
        }
    }

    @Test
    fun `status, heart-rate and Free Ride colours stand out on a glass card`() {
        val colours = mapOf(
            "connected" to Palette.Connected,
            "connecting" to Palette.Connecting,
            "heart rate" to Palette.HeartRate,
            "Free Ride" to Palette.FreeRide,
        )
        for (glassCard in glassCards) {
            for ((name, colour) in colours) assertContrast(name, colour, glassCard, GRAPHIC)
        }
    }

    @Test
    fun `a status chip's word reads on its tint over glass`() {
        val tints = mapOf(
            "connected" to Palette.ConnectedTint,
            "connecting" to Palette.ConnectingTint,
            "lost" to Palette.LostTint,
        )
        for (glassCard in glassCards) {
            for ((name, tint) in tints) {
                assertContrast("text on the $name tint", Palette.TextPrimary, tint.compositeOver(glassCard), TEXT)
            }
        }
    }

    @Test
    fun `the destructive button's words read on it`() {
        assertContrast("base on lost", Palette.Base, Palette.Lost, TEXT)
    }

    @Test
    fun `every step-profile colour stands out on a glass card`() {
        for (glassCard in glassCards) {
            for ((fraction, colour) in Palette.IntensityStops) {
                assertContrast("intensity at $fraction of Steady Watts", colour, glassCard, GRAPHIC)
            }
        }
    }

    @Test
    fun `overlay text reads on the TV card over white and black video`() {
        for (video in listOf(Color.White, Color.Black)) {
            val card = Palette.TvCardFill.compositeOver(video)
            assertContrast("text primary over $video", Palette.TextPrimary, card, TEXT)
            assertContrast("text secondary over $video", Palette.TextSecondary, card, TEXT)
            assertContrast("under the band over $video", Palette.BandUnder, card, TEXT)
            assertContrast("in the band over $video", Palette.BandIn, card, TEXT)
            assertContrast("over the band over $video", Palette.BandOver, card, TEXT)
            assertContrast("highlight over $video", Palette.Highlight, card, TEXT)
        }
    }

    @Test
    fun `the lost mark and step-profile colours stand out on the TV card over white and black video`() {
        for (video in listOf(Color.White, Color.Black)) {
            val card = Palette.TvCardFill.compositeOver(video)
            assertContrast("lost mark over $video", Palette.Lost, card, GRAPHIC)
            for ((fraction, colour) in Palette.IntensityStops) {
                assertContrast("intensity at $fraction of Steady Watts over $video", colour, card, GRAPHIC)
            }
        }
    }

    @Test
    fun `a thumbnail's length reads on its backing over white and black pictures`() {
        for (picture in listOf(Color.White, Color.Black)) {
            val backing = Palette.ThumbnailLabelFill.compositeOver(picture)
            assertContrast("length over $picture", Palette.TextPrimary, backing, TEXT)
        }
    }

    @Test
    fun `banner text reads on the lost and in-band colours`() {
        assertContrast("Signal Lost banner", Palette.Base, Palette.Lost, TEXT)
        assertContrast("back banner", Palette.Base, Palette.BandIn, TEXT)
    }

    @Test
    fun `the accent stands out on the base`() {
        assertContrast("accent", Palette.Accent, Palette.Base, GRAPHIC)
    }

    @Test
    fun `text reads on both ends of the accent gradient`() {
        assertContrast("text on the gradient start", Palette.TextPrimary, Palette.Accent, TEXT)
        assertContrast("text on the gradient end", Palette.TextPrimary, Palette.AccentGradientEnd, TEXT)
    }

    @Test
    fun `the ratio matches WCAG's worked extremes`() {
        assertTrue(contrast(Color.White, Color.Black) in 20.99..21.01)
        assertTrue(contrast(Color.White, Color.White) in 0.99..1.01)
    }

    private fun assertContrast(name: String, foreground: Color, background: Color, minimum: Double) {
        val ratio = contrast(foreground, background)
        assertTrue(ratio >= minimum, "$name: contrast %.2f:1 is below %.1f:1".format(ratio, minimum))
    }

    /** The WCAG 2 contrast ratio, with [foreground] composited over the opaque [background]. */
    private fun contrast(foreground: Color, background: Color): Double {
        val a = luminance(foreground.compositeOver(background))
        val b = luminance(background)
        return (max(a, b) + 0.05) / (min(a, b) + 0.05)
    }

    /** WCAG 2 relative luminance of an opaque sRGB colour. */
    private fun luminance(colour: Color): Double {
        fun channel(c: Float): Double = if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        return 0.2126 * channel(colour.red) + 0.7152 * channel(colour.green) + 0.0722 * channel(colour.blue)
    }

    private companion object {
        const val TEXT = 4.5
        const val GRAPHIC = 3.0
    }
}
