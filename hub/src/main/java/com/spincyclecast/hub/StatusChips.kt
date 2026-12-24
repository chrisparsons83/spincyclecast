package com.spincyclecast.hub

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
import com.spincyclecast.hub.tv.TvStatus
import com.spincyclecast.shared.PlaylistStatus

/** How a status chip's device or link stands, and the colour that says so. */
internal enum class ChipState(val color: Color) {
    Connected(Palette.Connected),

    /** Being looked for or connected to. */
    Connecting(Palette.Connecting),

    /** Signal Lost, or a problem the rider should see. */
    Lost(Palette.Lost),

    /** Not available, and not being waited for. */
    Off(Palette.TextSecondary),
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
            problem -> ChipState.Lost
            connected -> ChipState.Connected
            // Not found yet: the Ride Hub is still looking.
            else -> ChipState.Connecting
        },
    )
}

/** One word on how things stand: a glass pill with a dot, tint and border in its [state]'s colour. */
@Composable
internal fun StatusChip(text: String, state: ChipState, fontWeight: FontWeight? = null) {
    Row(
        Modifier
            .glass(CardShape)
            .background(state.color.copy(alpha = if (state == ChipState.Lost) LOST_TINT_ALPHA else TINT_ALPHA), CardShape)
            .border(1.dp, state.color, CardShape)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).background(state.color, CircleShape))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = Palette.TextPrimary, fontWeight = fontWeight)
    }
}

private const val TINT_ALPHA = 0.12f

/** Lost is filled more strongly, so it catches the eye from the saddle. */
private const val LOST_TINT_ALPHA = 0.4f
