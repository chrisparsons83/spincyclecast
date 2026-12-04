package com.spincyclecast.hub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp

/** Before a ride (portrait). The wizard replaces it; for now it starts a Free Ride. */
@Composable
fun StartScreen(onStartFreeRide: () -> Unit, onOpenDebugSettings: () -> Unit, modifier: Modifier = Modifier) {
    ScreenOrientation(Orientation.Portrait)
    Surface(modifier.fillMaxSize()) {
        Column(
            Modifier.padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(32.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineLarge)
            Button(onClick = onStartFreeRide, modifier = Modifier.fillMaxWidth().height(72.dp)) {
                Text(stringResource(R.string.start_free_ride), style = MaterialTheme.typography.titleLarge)
            }
            TextButton(onClick = onOpenDebugSettings) {
                Text(stringResource(R.string.debug_settings))
            }
        }
    }
}

@Preview(widthDp = 360, heightDp = 720)
@Composable
private fun StartScreenPreview() {
    MaterialTheme { StartScreen(onStartFreeRide = {}, onOpenDebugSettings = {}) }
}
