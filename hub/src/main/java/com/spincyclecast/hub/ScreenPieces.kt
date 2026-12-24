package com.spincyclecast.hub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.spincyclecast.design.GlassCard
import com.spincyclecast.design.GradientButton
import com.spincyclecast.design.Palette

/** The space between a screen's edge (inside the bars) and its content. */
internal val PAGE_PADDING = 16.dp

/** The space between one card and the next. */
internal val CARD_GAP = 12.dp

/** The space between a card's edge and its content. */
internal val CARD_PADDING = 14.dp

/** A full-width [GlassCard] with its content padded and stacked [gap] apart. */
@Composable
internal fun SectionCard(modifier: Modifier = Modifier, gap: Dp = 8.dp, content: @Composable ColumnScope.() -> Unit) {
    GlassCard(modifier.fillMaxWidth()) {
        Column(Modifier.padding(CARD_PADDING), verticalArrangement = Arrangement.spacedBy(gap), content = content)
    }
}

/** The one main action at the end of a screen (Next, Start ride, Save), full width in the accent gradient. */
@Composable
internal fun PrimaryButton(label: String, onClick: () -> Unit, enabled: Boolean = true) {
    GradientButton(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().height(56.dp)) {
        Text(label, style = MaterialTheme.typography.titleMedium)
    }
}

/** A plain text action, such as Retry, in the accent lightened to read on glass. */
@Composable
internal fun LinkButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    TextButton(onClick, modifier, colors = ButtonDefaults.textButtonColors(contentColor = Palette.AccentText)) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

/** A text field on glass: its label, outline and errors in the palette's text shades, which read there. */
@Composable
internal fun glassTextFieldColors(): TextFieldColors = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Palette.AccentText,
    focusedLabelColor = Palette.AccentText,
    cursorColor = Palette.AccentText,
    errorBorderColor = Palette.LostText,
    errorLabelColor = Palette.LostText,
    errorCursorColor = Palette.LostText,
    errorSupportingTextColor = Palette.LostText,
)
