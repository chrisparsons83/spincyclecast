package com.spincyclecast.hub

import android.content.pm.ActivityInfo
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView

/** Which way up a screen shows. */
enum class Orientation(val activityInfoValue: Int) {
    Portrait(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT),
    Landscape(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE),
}

/** Turns the screen to [orientation] while this screen shows. */
@Composable
fun ScreenOrientation(orientation: Orientation) {
    val activity = LocalActivity.current
    DisposableEffect(activity, orientation) {
        activity?.requestedOrientation = orientation.activityInfoValue
        onDispose { }
    }
}

/** Keeps the display on while this screen shows. */
@Composable
fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}
