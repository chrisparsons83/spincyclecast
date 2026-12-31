package com.spincyclecast.design

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Inter, bundled (SIL Open Font License, `design/INTER-LICENSE.txt`): one variable file drawn at each weight the apps use. */
val Inter = inter()

/** [Inter] in its large-text cut (the top of its `opsz` axis), which sets letters tighter. */
val InterDisplay = inter(FontVariation.opticalSizing(32.sp))

private fun inter(vararg cut: FontVariation.Setting) = FontFamily(
    listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).map { weight ->
        Font(
            R.font.inter_variable,
            weight = weight,
            variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight), *cut),
        )
    },
)

/** The OpenType feature for tabular figures, so live numbers don't jitter sideways as they change. */
const val TABULAR_FIGURES = "tnum"

/** Text in Inter with tabular figures; for any number that changes as the rider watches. */
fun TextStyle.withTabularFigures(): TextStyle = copy(fontFeatureSettings = TABULAR_FIGURES)

/**
 * The Ride Hub's type scale, defined once so another pass at the sizes is
 * cheap. Everything is in sp, so the phone's font-size setting still applies.
 */
object RideHubType {
    val PageTitle = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 28.sp)
    val CardTitle = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp)
    val Body = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp)

    /** Secondary text and labels. */
    val Secondary = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp)

    /** The Ride Screen's live-numbers row. */
    val LiveNumbers = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 28.sp, lineHeight = 34.sp)
        .withTabularFigures()

    /** The Ride Screen's overlay pad arrows. */
    val ArrowLabel = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 28.sp, lineHeight = 34.sp)

    /** The Ride Screen's big button labels: Pause, Skip video, End ride and the overlay's show or hide. */
    val BigButtonLabel = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, lineHeight = 24.sp)
}

/**
 * Material's typography in Inter, with the type scale on the roles it maps to:
 * page title on headlineSmall, card title on titleMedium, body on bodyMedium,
 * secondary text and labels on bodySmall and labelMedium. Other roles keep
 * Material's sizes, so a screen not yet moved onto the scale keeps its size.
 */
val RideHubTypography: Typography = Typography().let { m3 ->
    fun TextStyle.inInter() = copy(fontFamily = Inter)
    Typography(
        displayLarge = m3.displayLarge.inInter(),
        displayMedium = m3.displayMedium.inInter(),
        displaySmall = m3.displaySmall.inInter(),
        headlineLarge = m3.headlineLarge.inInter(),
        headlineMedium = m3.headlineMedium.inInter(),
        headlineSmall = RideHubType.PageTitle,
        titleLarge = m3.titleLarge.inInter(),
        titleMedium = RideHubType.CardTitle,
        titleSmall = m3.titleSmall.inInter(),
        bodyLarge = m3.bodyLarge.inInter(),
        bodyMedium = RideHubType.Body,
        bodySmall = RideHubType.Secondary,
        labelLarge = m3.labelLarge.inInter(),
        labelMedium = RideHubType.Secondary,
        labelSmall = m3.labelSmall.inInter(),
    )
}
