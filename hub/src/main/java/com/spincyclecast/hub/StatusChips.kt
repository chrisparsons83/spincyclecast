package com.spincyclecast.hub

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.spincyclecast.hub.tv.TvStatus
import com.spincyclecast.shared.PlaylistStatus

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
        if (problem) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
    )
}

/** One word on how things stand, in a coloured box; [color] is only for a state that must stand out. */
@Composable
internal fun StatusChip(
    text: String,
    color: Color = MaterialTheme.colorScheme.secondaryContainer,
    fontWeight: FontWeight? = null,
) {
    Surface(color = color, shape = MaterialTheme.shapes.small) {
        Text(
            text,
            Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = fontWeight,
        )
    }
}
