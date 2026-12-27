package com.spincyclecast.tv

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
    val screen = LocalContext.current.resources.displayMetrics
    fillMaxWidth().height(with(LocalDensity.current) { OverlayWindow.bandHeightPixels(screen).toDp() })
}

/** How wide [OverlayWindow] makes a strip's window. */
@Composable
internal fun stripWidth(): Dp {
    val screen = LocalContext.current.resources.displayMetrics
    return with(LocalDensity.current) { OverlayWindow.stripWidthPixels(screen).toDp() }
}
