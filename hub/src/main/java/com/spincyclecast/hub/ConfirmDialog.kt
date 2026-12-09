package com.spincyclecast.hub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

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
    AlertDialog(
        onDismissRequest = onSafe,
        modifier = Modifier.safeDrawingPadding(),
        title = { Text(title, style = MaterialTheme.typography.headlineMedium) },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Button(onClick = onSafe, modifier = Modifier.weight(1f).height(buttonHeight)) {
                    Text(safeLabel, style = MaterialTheme.typography.titleLarge)
                }
                Button(
                    onClick = onDestructive,
                    modifier = Modifier.weight(1f).height(buttonHeight),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) {
                    Text(destructiveLabel, style = MaterialTheme.typography.titleLarge)
                }
            }
        },
    )
}
