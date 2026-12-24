package com.spincyclecast.tv

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import com.spincyclecast.design.InterDisplay
import com.spincyclecast.design.withTabularFigures

/**
 * What the Telemetry Overlay and its banner write in: Inter with tabular
 * figures. The overlay windows have no theme around them, so each line asks
 * for it; sizes and weights are each line's own, read from across the room.
 * Inter is wider than the system font #78 laid the cards out for, so it is
 * drawn in its large-text cut and tracked a little tighter: what keeps an
 * h:mm:ss clock whole in a strip.
 */
internal val OverlayText = TextStyle(fontFamily = InterDisplay, letterSpacing = (-0.025).em).withTabularFigures()

/**
 * [OverlayText] for the lines naming a step, which don't tick and have width to
 * spare: no tighter tracking, and no tabular figures, which widen the hyphen
 * too and space out "Cool-down".
 */
internal val OverlayWords = OverlayText.copy(letterSpacing = TextUnit.Unspecified, fontFeatureSettings = null)
