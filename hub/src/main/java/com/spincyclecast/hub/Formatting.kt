package com.spincyclecast.hub

import java.util.Locale

/** Shown for a number there is nothing to show for. */
const val NO_VALUE = "—"

/** A ride time as m:ss, or h:mm:ss from an hour. */
fun formatDuration(seconds: Int): String {
    val h = seconds / 3600
    val m = seconds % 3600 / 60
    val s = seconds % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s) else String.format(Locale.US, "%d:%02d", m, s)
}

/** A change in a figure with its sign, such as +3 or −4 (a real minus), and 0 for none. */
fun formatChange(change: Int): String = when {
    change > 0 -> "+$change"
    change < 0 -> "−${-change}"
    else -> "0"
}
