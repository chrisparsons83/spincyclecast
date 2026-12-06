package com.spincyclecast.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The Signal Lost bar across the top of the TV: red while a source is lost, calmer for a "back" message. */
@Composable
fun SignalBanner(banner: OverlayBanner, modifier: Modifier = Modifier) {
    Text(
        banner.text,
        modifier.fillMaxWidth().background(if (banner.lost) LOST else BACK).padding(horizontal = 24.dp, vertical = 12.dp),
        color = Color.White,
        fontSize = 30.sp,
        fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Center,
    )
}

private val LOST = Color(0xFFD32F2F)
private val BACK = Color(0xFF2E7D32)

@Preview(widthDp = 960, heightDp = 60)
@Composable
private fun SignalLostBannerPreview() = SignalBanner(OverlayBanner("Bike Signal Lost · pausing in 7 s", lost = true))
