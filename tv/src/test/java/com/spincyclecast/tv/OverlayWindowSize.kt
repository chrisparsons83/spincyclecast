package com.spincyclecast.tv

import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import com.spincyclecast.shared.OverlaySide

/** The share of the screen [OverlayWindow] gives the overlay's window docked to [side]. */
internal fun Modifier.overlayWindowSize(side: OverlaySide): Modifier = if (side.isStrip) {
    fillMaxHeight().fillMaxWidth(OverlayWindow.STRIP_WIDTH.toFloat())
} else {
    fillMaxWidth().fillMaxHeight(OverlayWindow.BAND_HEIGHT.toFloat())
}
