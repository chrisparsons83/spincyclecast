package com.spincyclecast.hub

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.spincyclecast.design.GlassButton
import com.spincyclecast.design.withTabularFigures

/** A value with large − and + buttons either side, each disabled at its limit. */
@Composable
fun Stepper(
    label: String,
    value: String,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit,
    canDecrease: Boolean,
    canIncrease: Boolean,
    decreaseLabel: String = "−",
    increaseLabel: String = "+",
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        GlassButton(onClick = onDecrease, enabled = canDecrease) { Text(decreaseLabel) }
        Text(
            value,
            Modifier.width(80.dp),
            style = MaterialTheme.typography.titleMedium.withTabularFigures(),
            textAlign = TextAlign.Center,
        )
        GlassButton(onClick = onIncrease, enabled = canIncrease) { Text(increaseLabel) }
    }
}
