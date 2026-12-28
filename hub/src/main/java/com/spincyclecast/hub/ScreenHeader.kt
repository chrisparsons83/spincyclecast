package com.spincyclecast.hub

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.spincyclecast.design.GlassIconButton
import com.spincyclecast.design.GlowBackdrop
import com.spincyclecast.design.SpinCycleTheme

/**
 * The Ride Hub's one theme, around the app, the previews and the screenshot
 * test: always dark, on the glow backdrop, which fills the window and so runs
 * behind the status and navigation bars.
 */
@Composable
fun RideHubTheme(content: @Composable () -> Unit) {
    SpinCycleTheme { GlowBackdrop(Modifier.fillMaxSize()) { content() } }
}

/**
 * The header every Ride Hub screen opens with: Back (when there is somewhere to
 * go back to), the [title] with an optional [subtitle] (none on the Ride
 * Screen, whose chips need the room, so [inTitlePlace] uses what they leave), and the screen's [actions], mostly icon
 * buttons. It pads itself clear of the status bar and the
 * camera cutout above it.
 */
@Composable
fun ScreenHeader(
    title: String?,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    backEnabled: Boolean = true,
    inTitlePlace: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            HeaderIconButton(R.drawable.ic_back, stringResource(R.string.back), onBack, enabled = backEnabled)
        }
        Column(Modifier.weight(1f)) {
            if (title != null) Text(title, style = MaterialTheme.typography.headlineSmall)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            inTitlePlace()
        }
        actions()
    }
}

/** One of the header's round icon buttons; [label] is the word it stands for, which TalkBack reads and tests find. */
@Composable
fun HeaderIconButton(@DrawableRes icon: Int, label: String, onClick: () -> Unit, enabled: Boolean = true) {
    GlassIconButton(painterResource(icon), label, onClick, enabled = enabled)
}

/**
 * What a screen's body pads itself clear of: the navigation bar and the camera
 * cutout, on whichever sides they fall. The [ScreenHeader] takes care of the
 * top; a screen with no header, or a dialog, uses `safeDrawingPadding()`.
 */
val ScreenBodyInsets: WindowInsets
    @Composable get() = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
