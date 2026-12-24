package com.spincyclecast.hub

import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.spincyclecast.design.CardShape
import com.spincyclecast.design.solidGlass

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
