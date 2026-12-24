package com.spincyclecast.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spincyclecast.design.CardShape
import com.spincyclecast.design.Palette

/**
 * The Signal Lost bar along the top of the TV, shaped and inset like the
 * overlay's cards: the lost colour while a source is lost, the in-band colour
 * for a "back" message.
 */
@Composable
fun SignalBanner(banner: OverlayBanner, modifier: Modifier = Modifier) {
    Text(
        banner.text,
        modifier.fillMaxWidth()
            .padding(start = CARD_GAP, top = CARD_GAP, end = CARD_GAP)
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

@Preview(widthDp = 960, heightDp = 68)
@Composable
private fun SignalLostBannerPreview() = SignalBanner(OverlayBanner("Bike Signal Lost · pausing in 7 s", lost = true))
