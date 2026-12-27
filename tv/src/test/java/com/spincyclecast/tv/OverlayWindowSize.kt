package com.spincyclecast.tv

import android.util.DisplayMetrics
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import com.spincyclecast.shared.OverlaySide

/** The room [OverlayWindow] gives the overlay's window docked to [side]. */
@Composable
internal fun Modifier.overlayWindowSize(side: OverlaySide): Modifier = if (side.isStrip) {
    fillMaxHeight().width(stripWidth())
} else {
    fillMaxWidth().height(onThisScreen(OverlayWindow.Companion::bandHeightPixels))
}

/** How wide [OverlayWindow] makes a strip's window. */
@Composable
internal fun stripWidth(): Dp = onThisScreen(OverlayWindow.Companion::stripWidthPixels)

/** What [pixels] makes of this screen, in dp. */
@Composable
private fun onThisScreen(pixels: (DisplayMetrics) -> Int): Dp {
    val screen = LocalContext.current.resources.displayMetrics
    return with(LocalDensity.current) { pixels(screen).toDp() }
}
