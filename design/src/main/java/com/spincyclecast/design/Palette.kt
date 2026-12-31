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

    /** The backdrop's soft violet glow, at its centre; it fades to nothing. Glass shows it through. */
    val Glow1 = Color(0x737C4DFF)

    /** The backdrop's soft magenta glow, at its centre; it fades to nothing. */
    val Glow2 = Color(0x59E040FB)

    /** Violet: selection, links and the primary gradient's start. */
    val Accent = Color(0xFF7B5CF0)

    /** Magenta: where the primary gradient ends. */
    val AccentGradientEnd = Color(0xFFBE3FB4)

    /** Accent-coloured text and links: [Accent] lightened until small text reads on glass. */
    val AccentText = Color(0xFFC4B5FF)

    val TextPrimary = Color(0xFFFFFFFF)
    val TextSecondary = Color(0xB3FFFFFF)

    /** Faux glass, first layer: [Base], see-through enough that the glows behind tint the card. */
    val GlassTint = Base.copy(alpha = 0.65f)

    /** Faux glass, second layer: a white sheen, strongest at the card's top edge... */
    val GlassSheenTop = Color(0x14FFFFFF)

    /** ...fading almost to nothing at its bottom. */
    val GlassSheenBottom = Color(0x05FFFFFF)

    /** A glass card's border along its top edge, where the light catches it... */
    val GlassHighlight = Color(0x4DFFFFFF)

    /** ...fading to this along its bottom edge. */
    val GlassBorder = Color(0x14FFFFFF)

    /**
     * A Telemetry Overlay tile's glass: [Base], see-through enough to show the video
     * faintly and opaque enough that every overlay colour reads over it with
     * nothing else between, whatever the video.
     */
    val TvCardFill = Base.copy(alpha = 0.86f)

    /** Behind the length on a video's thumbnail: opaque enough that it reads over any picture. */
    val ThumbnailLabelFill = Base.copy(alpha = 0.85f)

    /** Below the target band. */
    val BandUnder = Color(0xFF5AB0FF)

    /** In the target band. */
    val BandIn = Color(0xFF5BD46A)

    /** Over the target band. */
    val BandOver = Color(0xFFFF8A6E)

    /** The last 10 seconds of a step. */
    val Highlight = Color(0xFFFFD43B)

    /**
     * Over a Telemetry Overlay tile whose number is in range: quiet, so white
     * still reads on it. Out of range the tile fills solid with [BandUnder] or
     * [BandOver], and the next step's tile with [Highlight].
     */
    val InRangeTint = BandIn.copy(alpha = 0.26f)

    /** Text and marks on a tile filled solid with [BandUnder], [BandOver] or [Highlight]. */
    val OnSolidFill = Base

    /** A step on the Watts Guide: the accent, brighter for the one being ridden... */
    val GuideCurrent = Color(0xD9A08BFF)

    /** ...plain for those to come... */
    val GuideUpcoming = Accent.copy(alpha = 0.6f)

    /** ...and faint for those done. */
    val GuidePast = Accent.copy(alpha = 0.35f)

    /** The rider's line and dot on the Watts Guide, white on every fill. */
    val GuideRider = Color(0xFFFFFFFF)

    /** The three steps' colours on a solid fill. */
    val GuideCurrentOnSolidFill = OnSolidFill.copy(alpha = 0.8f)
    val GuideUpcomingOnSolidFill = OnSolidFill.copy(alpha = 0.5f)
    val GuidePastOnSolidFill = OnSolidFill.copy(alpha = 0.25f)

    /** The heart-rate line, and an Endurance ride's HR band behind it, on the ride's HR chart. */
    val HeartRate = Color(0xFF2FD0A5)

    /** Signal Lost, errors, and what removes or deletes something. */
    val Lost = Color(0xFFFF3B30)

    /** Error and warning text, and the words on a delete action: [Lost] lightened until small text reads on glass. */
    val LostText = Color(0xFFFF8A80)

    /** A status chip for the bike, HR Strap or TV that is up... */
    val Connected = BandIn

    /** ...or still being looked for or connected to. One that is lost, or has a problem, is [Lost]. */
    val Connecting = Highlight

    /** A status chip's fill over its glass, faint enough that its word stays readable... */
    val ConnectedTint = Connected.copy(alpha = 0.12f)

    val ConnectingTint = Connecting.copy(alpha = 0.12f)

    /** ...and stronger for an alert, so it catches the eye from the saddle. */
    val LostTint = Lost.copy(alpha = 0.4f)

    val Endurance = Color(0xFF4DA3FF)
    val Intervals = Color(0xFFFF5A4E)
    val Hills = Color(0xFFFF9A3C)
    val Variance = Color(0xFFB5E655)

    /** A Free Ride on History: a neutral, as it belongs to no Workout Family. */
    val FreeRide = Color(0x73FFFFFF)

    /**
     * The step-profile intensity scale: fraction of Steady Watts to colour,
     * blue (easy) through cyan, yellow and orange to red (hard), lightened to
     * sit on the dark backdrop without shouting.
     */
    val IntensityStops: List<Pair<Double, Color>> = listOf(
        0.65 to Color(0xFF5C9BFF),
        0.85 to Color(0xFF4FD1E0),
        1.0 to Color(0xFFFFD166),
        1.2 to Color(0xFFFF9F5A),
        1.4 to Color(0xFFFF6B6B),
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
