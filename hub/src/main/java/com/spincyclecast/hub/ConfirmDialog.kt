package com.spincyclecast.hub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.spincyclecast.design.GradientButton
import com.spincyclecast.design.Palette

/**
 * A question with two large buttons: the safe choice on the left, which
 * dismissing the dialog also picks, and the destructive one on the right.
 */
@Composable
fun ConfirmDialog(
    title: String,
    safeLabel: String,
    destructiveLabel: String,
    onSafe: () -> Unit,
    onDestructive: () -> Unit,
    buttonHeight: Dp = 64.dp,
) {
    GlassDialog(
        title = title,
        onDismissRequest = onSafe,
        buttons = {
            Row(horizontalArrangement = Arrangement.spacedBy(CARD_GAP)) {
                GradientButton(onClick = onSafe, modifier = Modifier.weight(1f).height(buttonHeight)) {
                    Text(safeLabel, style = MaterialTheme.typography.titleMedium)
                }
                Button(
                    onClick = onDestructive,
                    modifier = Modifier.weight(1f).height(buttonHeight),
                    colors = ButtonDefaults.buttonColors(containerColor = Palette.Lost, contentColor = Palette.Base),
                ) {
                    Text(destructiveLabel, style = MaterialTheme.typography.titleMedium)
                }
            }
        },
    )
}
