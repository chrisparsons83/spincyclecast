package com.spincyclecast.design

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.unit.dp

/**
 * The backdrop every screen sits on: [Palette.Base] fading to
 * [Palette.BaseSecondStop], with two large soft glows that never move. It
 * fills whatever it is given, so drawn full screen it runs behind both bars.
 */
@Composable
fun GlowBackdrop(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(
        modifier
            .background(Brush.verticalGradient(listOf(Palette.Base, Palette.BaseSecondStop)))
            .drawBehind {
                val reach = size.maxDimension * GLOW_REACH
                drawCircle(
                    Brush.radialGradient(listOf(Palette.Glow1, Color.Transparent), Offset(0f, size.height * 0.15f), reach),
                    radius = reach,
                    center = Offset(0f, size.height * 0.15f),
                )
                drawCircle(
                    Brush.radialGradient(listOf(Palette.Glow2, Color.Transparent), Offset(size.width, size.height * 0.85f), reach),
                    radius = reach,
                    center = Offset(size.width, size.height * 0.85f),
                )
            },
    ) {
        CompositionLocalProvider(LocalContentColor provides Palette.TextPrimary) { content() }
    }
}

/** How far each glow spreads, as a fraction of the backdrop's longer side. */
private const val GLOW_REACH = 0.6f

/**
 * A faux-glass card: a translucent tinted fill, a thin light border and
 * [CardShape]. A [selected] card is outlined in the accent; with [onClick]
 * the whole card is the tap target.
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    selected: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val border = if (selected) BorderStroke(2.dp, Palette.Accent) else BorderStroke(1.dp, Palette.GlassBorder)
    val inside: @Composable () -> Unit = { Column(content = content) }
    if (onClick == null) {
        Surface(modifier, shape = CardShape, color = Palette.GlassFill, contentColor = Palette.TextPrimary, border = border, content = inside)
    } else {
        Surface(
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            shape = CardShape,
            color = Palette.GlassFill,
            contentColor = Palette.TextPrimary,
            border = border,
            content = inside,
        )
    }
}

/** The primary action on a screen (Start, Pause, Save): a violet → magenta gradient. */
@Composable
fun GradientButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    val shape = ButtonDefaults.shape
    Button(
        onClick = onClick,
        modifier = modifier
            .alpha(if (enabled) 1f else DISABLED_ALPHA)
            .background(Brush.horizontalGradient(listOf(Palette.Accent, Palette.AccentGradientEnd)), shape),
        enabled = enabled,
        shape = shape,
        colors = ButtonDefaults.buttonColors(
            containerColor = Color.Transparent,
            contentColor = Palette.TextPrimary,
            disabledContainerColor = Color.Transparent,
            disabledContentColor = Palette.TextPrimary,
        ),
        contentPadding = contentPadding,
        content = content,
    )
}

private const val DISABLED_ALPHA = 0.38f

/**
 * A round glass icon button, at least 48 dp. [label] is what TalkBack reads
 * and tests find it by, as the word the icon stands for.
 */
@Composable
fun GlassIconButton(
    painter: Painter,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    IconButton(
        onClick = onClick,
        modifier = modifier
            .size(ICON_BUTTON_SIZE)
            .background(Palette.GlassFill, CircleShape)
            .border(1.dp, Palette.GlassBorder, CircleShape),
        enabled = enabled,
        colors = IconButtonDefaults.iconButtonColors(contentColor = Palette.TextPrimary),
    ) {
        Icon(painter, contentDescription = label)
    }
}

private val ICON_BUTTON_SIZE = 48.dp
