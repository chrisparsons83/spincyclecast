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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.compositeOver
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
                // Inside the screen rather than in its corners, so they sit behind the cards and glass has colour to show.
                val reach = size.maxDimension * GLOW_REACH
                for ((glow, x, y) in GLOWS) {
                    val centre = Offset(size.width * x, size.height * y)
                    drawCircle(Brush.radialGradient(listOf(glow, Color.Transparent), centre, reach), radius = reach, center = centre)
                }
            },
    ) {
        CompositionLocalProvider(LocalContentColor provides Palette.TextPrimary) { content() }
    }
}

/** How far each glow spreads, as a fraction of the backdrop's longer side. */
private const val GLOW_REACH = 0.55f

/** Each glow and where its centre sits, as fractions of the backdrop's width and height. */
private val GLOWS = listOf(
    Triple(Palette.Glow1, 0.15f, 0.3f),
    Triple(Palette.Glow2, 0.9f, 0.72f),
)

/**
 * Draws faux glass in [shape]: a [Palette.GlassTint] the backdrop shows
 * through, a white sheen strongest at the top, and a border that catches the
 * light along the top edge and fades along the bottom. A [selected] border is
 * the accent instead. There is no real blur (ADR 0006).
 */
fun Modifier.glass(shape: Shape, selected: Boolean = false): Modifier =
    background(Palette.GlassTint, shape)
        .background(Brush.verticalGradient(listOf(Palette.GlassSheenTop, Palette.GlassSheenBottom)), shape)
        .border(
            if (selected) SELECTED_BORDER else GLASS_BORDER_WIDTH,
            if (selected) SolidColor(Palette.Accent) else GLASS_EDGE,
            shape,
        )

/**
 * The Telemetry Overlay's glass, in [CardShape] with the same border as
 * [glass]: a [Palette.TvCardFill] the video shows faintly through, with no
 * sheen to lighten it.
 */
fun Modifier.tvGlass(): Modifier =
    background(Palette.TvCardFill, CardShape)
        .border(GLASS_BORDER_WIDTH, GLASS_EDGE, CardShape)

private val GLASS_BORDER_WIDTH = 1.dp
private val SELECTED_BORDER = 2.dp

/** Glass over an opaque [Palette.Base], for a dialog, where the screen behind must not show through its words. */
fun Modifier.solidGlass(shape: Shape): Modifier = background(Palette.Base, shape).glass(shape)

/** The light border on glass: it catches the light along the top edge and fades along the bottom. */
private val GLASS_EDGE = Brush.verticalGradient(listOf(Palette.GlassHighlight, Palette.GlassBorder))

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
    val inside: @Composable () -> Unit = { Column(content = content) }
    val glassy = modifier.glass(CardShape, selected)
    if (onClick == null) {
        Surface(glassy, shape = CardShape, color = Color.Transparent, contentColor = Palette.TextPrimary, content = inside)
    } else {
        Surface(
            onClick = onClick,
            modifier = glassy,
            enabled = enabled,
            shape = CardShape,
            color = Color.Transparent,
            contentColor = Palette.TextPrimary,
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

/**
 * Any other action on a screen: a see-through glass button beside the
 * [GradientButton]. A [selected] one, the choice in use, is filled with the accent.
 */
@Composable
fun GlassButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    selected: Boolean = false,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    val fill = if (selected) Palette.Accent else Palette.GlassSheenTop.compositeOver(Palette.GlassTint)
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.alpha(if (enabled) 1f else DISABLED_ALPHA),
        enabled = enabled,
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = fill,
            contentColor = Palette.TextPrimary,
            disabledContainerColor = fill,
            disabledContentColor = Palette.TextPrimary,
        ),
        border = BorderStroke(1.dp, GLASS_EDGE),
        contentPadding = contentPadding,
        content = content,
    )
}

private const val DISABLED_ALPHA = 0.38f

/**
 * A round glass icon button, at least 48 dp. [label] is what TalkBack reads
 * and tests find it by, as the word the icon stands for. A [selected] one, the
 * choice in use, is filled with the accent, as a [GlassButton] is.
 */
@Composable
fun GlassIconButton(
    painter: Painter,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    selected: Boolean = false,
) {
    IconButton(
        onClick = onClick,
        modifier = modifier
            .size(ICON_BUTTON_SIZE)
            .then(
                if (selected) {
                    Modifier.background(Palette.Accent, CircleShape).border(GLASS_BORDER_WIDTH, GLASS_EDGE, CircleShape)
                } else {
                    Modifier.glass(CircleShape)
                },
            ),
        enabled = enabled,
        colors = IconButtonDefaults.iconButtonColors(contentColor = Palette.TextPrimary),
    ) {
        Icon(painter, contentDescription = label)
    }
}

private val ICON_BUTTON_SIZE = 48.dp
