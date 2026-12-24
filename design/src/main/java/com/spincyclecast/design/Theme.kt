package com.spincyclecast.design

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.unit.dp

/** The one card corner both apps use. */
val CardCorner = 16.dp

/** The one card shape both apps use. */
val CardShape = RoundedCornerShape(CardCorner)

/** White at [alpha] laid on [Palette.Base], for the opaque surfaces Material needs (dialogs, menus). */
private fun raised(alpha: Float): Color = Color.White.copy(alpha = alpha).compositeOver(Palette.Base)

/**
 * Material's dark colour scheme from the palette, so stock components (dialogs,
 * text fields, switches, sliders) pick up the look. There is no light scheme.
 */
val DarkColors: ColorScheme = darkColorScheme(
    primary = Palette.Accent,
    onPrimary = Palette.TextPrimary,
    primaryContainer = Palette.Accent,
    onPrimaryContainer = Palette.TextPrimary,
    inversePrimary = Palette.Accent,
    secondary = Palette.AccentGradientEnd,
    onSecondary = Palette.TextPrimary,
    secondaryContainer = raised(0.14f),
    onSecondaryContainer = Palette.TextPrimary,
    tertiary = Palette.BandIn,
    onTertiary = Palette.Base,
    background = Palette.Base,
    onBackground = Palette.TextPrimary,
    surface = Palette.Base,
    onSurface = Palette.TextPrimary,
    surfaceVariant = raised(0.08f),
    onSurfaceVariant = Palette.TextSecondary,
    surfaceTint = Palette.Accent,
    surfaceBright = raised(0.14f),
    surfaceDim = Palette.Base,
    surfaceContainerLowest = Palette.Base,
    surfaceContainerLow = raised(0.04f),
    surfaceContainer = raised(0.06f),
    surfaceContainerHigh = raised(0.09f),
    surfaceContainerHighest = raised(0.12f),
    outline = Palette.GlassHighlight.compositeOver(Palette.Base),
    outlineVariant = Palette.GlassSheenTop.compositeOver(Palette.Base),
    error = Palette.Lost,
    onError = Palette.Base,
    errorContainer = Palette.Lost,
    onErrorContainer = Palette.Base,
)

/**
 * The dark look: [DarkColors] and Inter on [RideHubTypography]. Always dark,
 * whatever the system setting.
 */
@Composable
fun SpinCycleTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkColors,
        typography = RideHubTypography,
        content = content,
    )
}
