package com.spincyclecast.hub

import android.content.pm.ActivityInfo
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import java.util.Locale

/** Turns the screen to [orientation] while this screen shows (an `ActivityInfo.SCREEN_ORIENTATION_*` value). */
@Composable
fun ScreenOrientation(orientation: Int) {
    val activity = LocalActivity.current
    DisposableEffect(activity, orientation) {
        activity?.requestedOrientation = orientation
        onDispose { }
    }
}

const val PORTRAIT = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
const val LANDSCAPE = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE

/** Keeps the display on while this screen shows. */
@Composable
fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}

/** Shown for a number there is nothing to show for. */
const val NO_VALUE = "—"

/** A ride time as m:ss, or h:mm:ss from an hour. */
fun formatDuration(seconds: Int): String {
    val h = seconds / 3600
    val m = seconds % 3600 / 60
    val s = seconds % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s) else String.format(Locale.US, "%d:%02d", m, s)
}
