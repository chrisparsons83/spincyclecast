package com.spincyclecast.tv

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Starts the TV Companion when the TV device boots, so the Ride Hub finds it without anyone opening it. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) CompanionService.start(context)
    }
}
