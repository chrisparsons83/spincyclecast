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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.spincyclecast.design.CardShape
import com.spincyclecast.design.GradientButton
import com.spincyclecast.design.Palette
import com.spincyclecast.design.solidGlass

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
            Row(horizontalArrangement = Arrangement.spacedBy(CardGap)) {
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

/**
 * A dialog on a glass card, padded clear of the bars: its [title], any [text]
 * and then the [buttons].
 */
@Composable
internal fun GlassDialog(
    title: String,
    onDismissRequest: () -> Unit,
    buttons: @Composable () -> Unit,
    text: (@Composable () -> Unit)? = null,
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        modifier = Modifier.safeDrawingPadding().solidGlass(CardShape),
        shape = CardShape,
        // The glass is the modifier's: the dialog's own surface would paint over it.
        containerColor = Color.Transparent,
        title = { Text(title, style = MaterialTheme.typography.headlineSmall) },
        text = text,
        confirmButton = buttons,
    )
}
