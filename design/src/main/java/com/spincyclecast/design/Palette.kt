package com.spincyclecast.design

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

/**
 * Every colour either app draws in (ADR 0006). The values are starting points
 * meant to be retuned; `PaletteContrastTest` is the only hard limit. The accent
 * is never orange or red: those mean intensity and "over the band".
 */
object Palette {
    /** The deep indigo-violet everything sits on; the launch window's background matches it (`design_base`). */
    val Base = Color(0xFF1E1740)

    /** The backdrop gradient's lower stop, a little lighter than [Base]. */
    val BaseSecondStop = Color(0xFF2A1F5C)

    /** The backdrop's soft violet glow, at low alpha. */
    val Glow1 = Color(0x597C4DFF)

    /** The backdrop's soft magenta glow, at low alpha. */
    val Glow2 = Color(0x40E040FB)

    /** Violet: selection, links and the primary gradient's start. */
    val Accent = Color(0xFF7B5CF0)

    /** Magenta: where the primary gradient ends. */
    val AccentGradientEnd = Color(0xFFBE3FB4)

    val TextPrimary = Color(0xFFFFFFFF)
    val TextSecondary = Color(0xB3FFFFFF)

    /** A glass card's fill, drawn over [Base]. */
    val GlassFill = Color(0x14FFFFFF)

    /** A glass card's thin light border. */
    val GlassBorder = Color(0x24FFFFFF)

    /** The Telemetry Overlay's card: [Base], see-through enough to show the video and opaque enough to read over it. */
    val TvCardFill = Base.copy(alpha = 0.8f)

    /** Below the target band. */
    val BandUnder = Color(0xFF5AB0FF)

    /** In the target band. */
    val BandIn = Color(0xFF5BD46A)

    /** Over the target band. */
    val BandOver = Color(0xFFFF6B4A)

    /** The last 10 seconds of a step. */
    val Highlight = Color(0xFFFFD43B)

    /** Signal Lost, and errors. */
    val Lost = Color(0xFFFF3B30)

    val Endurance = Color(0xFF4DA3FF)
    val Intervals = Color(0xFFFF5A4E)
    val Hills = Color(0xFFFF9A3C)
    val Variance = Color(0xFFB5E655)

    /** The step-profile intensity scale: fraction of Steady Watts to colour, blue (easy) through to red (hard). */
    val IntensityStops: List<Pair<Double, Color>> = listOf(
        0.65 to Color(0xFF3B7DD8),
        0.85 to Color(0xFF35B6D4),
        1.0 to Color(0xFFF2C14E),
        1.2 to Color(0xFFF08A3C),
        1.4 to Color(0xFFD9443A),
    )
}

/** Blue below about 65% of Steady Watts through to red from about 140%, blended between the [Palette.IntensityStops]. */
fun intensityColor(fractionOfSteadyWatts: Double): Color {
    val stops = Palette.IntensityStops
    if (fractionOfSteadyWatts <= stops.first().first) return stops.first().second
    for ((lower, upper) in stops.zipWithNext()) {
        if (fractionOfSteadyWatts <= upper.first) {
            val t = ((fractionOfSteadyWatts - lower.first) / (upper.first - lower.first)).toFloat()
            return lerp(lower.second, upper.second, t)
        }
    }
    return stops.last().second
}
