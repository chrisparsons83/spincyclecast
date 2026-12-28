package com.spincyclecast.hub

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.spincyclecast.design.CardShape
import com.spincyclecast.design.Palette
import com.spincyclecast.design.glass
import com.spincyclecast.hub.debug.TelemetrySourceChoice
import com.spincyclecast.hub.tv.TvStatus
import com.spincyclecast.shared.PlaylistStatus

/** How a status chip's device or link stands, and the colours that say so. */
internal enum class ChipState(val color: Color, val tint: Color) {
    Connected(Palette.Connected, Palette.ConnectedTint),

    /** Being looked for or connected to. */
    Connecting(Palette.Connecting, Palette.ConnectingTint),

    /** What the rider should notice: Signal Lost, a problem to fix, a paused ride, or numbers that aren't theirs. */
    Alert(Palette.Lost, Palette.LostTint),
}

/**
 * How the TV Companion stands, on wizard step 4 and the Ride Screen; the ride
 * never waits for it. During a ride it also says whether the Ride Queue is
 * playing ([playlist]); before one, whether the TV lacks the overlay
 * permission ([permissionMissing]), which the Ride Screen says on a line of
 * its own instead. A TV to update, a queue that failed or a missing
 * permission shows as a problem.
 */
@Composable
internal fun TvChip(status: TvStatus, playlist: PlaylistStatus? = null, permissionMissing: Boolean = false) {
    val connected = status == TvStatus.Connected
    val problem = status == TvStatus.UpdateNeeded || (connected && (playlist == PlaylistStatus.Failed || permissionMissing))
    StatusChip(
        stringResource(
            when (status) {
                TvStatus.NotFound -> R.string.tv_not_found
                TvStatus.Connected -> when {
                    permissionMissing -> R.string.tv_overlay_permission_missing
                    playlist == PlaylistStatus.Opened -> R.string.tv_playing_queue
                    playlist == PlaylistStatus.Failed -> R.string.tv_queue_failed
                    else -> R.string.tv_connected
                }
                TvStatus.UpdateNeeded -> R.string.tv_update_needed
            },
        ),
        when {
            problem -> ChipState.Alert
            connected -> ChipState.Connected
            // Not found yet: the Ride Hub is still looking.
            else -> ChipState.Connecting
        },
    )
}

/** What flags a Sandbox source: the wizard's [warning] and the Ride Screen's [chip]. */
internal data class SandboxFlag(@StringRes val warning: Int, @StringRes val chip: Int)

/** How this source is flagged; null on the real source, which is not. */
internal val TelemetrySourceChoice.sandboxFlag: SandboxFlag?
    get() = when (this) {
        TelemetrySourceChoice.Real -> null
        TelemetrySourceChoice.Simulated -> SandboxFlag(R.string.sandbox_warning_simulated, R.string.chip_simulated)
        is TelemetrySourceChoice.Replay -> SandboxFlag(R.string.sandbox_warning_replay, R.string.chip_replay)
    }

/**
 * That the numbers aren't the rider's: the Sandbox source a ride is on, for the
 * whole ride. Shows nothing on the real source.
 */
@Composable
internal fun SandboxSourceChip(source: TelemetrySourceChoice) {
    val label = source.sandboxFlag?.chip ?: return
    StatusChip(stringResource(label), ChipState.Alert, FontWeight.Bold)
}

/**
 * One word on how things stand: a glass pill, with a dot, tint and border in
 * its [state]'s colour. A chip with no [state] is only information.
 */
@Composable
internal fun StatusChip(text: String, state: ChipState? = null, fontWeight: FontWeight? = null) {
    Row(
        Modifier
            .glass(CardShape)
            .then(if (state == null) Modifier else Modifier.background(state.tint, CardShape).border(1.dp, state.color, CardShape))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (state != null) Box(Modifier.size(8.dp).background(state.color, CircleShape))
        Text(text, style = MaterialTheme.typography.labelMedium, color = Palette.TextPrimary, fontWeight = fontWeight)
    }
}
