package com.spincyclecast.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spincyclecast.design.CardShape
import com.spincyclecast.design.Palette
import com.spincyclecast.shared.OverlaySide

/**
 * The Signal Lost bar along the top of the TV, shaped like the overlay's
 * tiles: the lost colour while a source is lost, the in-band colour for a
 * "back" message. It keeps Overscan's margin from the screen's edges, and a
 * tile's gap from the overlay where it faces the one docked to [dockedSide],
 * null with no overlay up.
 */
@Composable
fun SignalBanner(banner: OverlayBanner, dockedSide: OverlaySide?, modifier: Modifier = Modifier) {
    Text(
        banner.text,
        modifier.fillMaxWidth()
            .padding(
                start = if (dockedSide == OverlaySide.Left) CARD_GAP else OVERSCAN_SIDE,
                top = if (dockedSide == OverlaySide.Top) CARD_GAP else OVERSCAN_TOP_BOTTOM,
                end = if (dockedSide == OverlaySide.Right) CARD_GAP else OVERSCAN_SIDE,
            )
            .testTag(SIGNAL_BANNER)
            .background(if (banner.lost) Palette.Lost else Palette.BandIn, CardShape)
            .padding(horizontal = 24.dp, vertical = 12.dp),
        // Dark on both: white doesn't read on the in-band green.
        color = Palette.Base,
        style = OverlayText,
        fontSize = 30.sp,
        fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Center,
    )
}

/** The test tag of the banner's coloured bar. */
internal const val SIGNAL_BANNER = "signal-banner"

@Preview(widthDp = 960, heightDp = 68)
@Composable
private fun SignalLostBannerPreview() = SignalBanner(OverlayBanner("Bike Signal Lost · pausing in 7 s", lost = true), dockedSide = null)
