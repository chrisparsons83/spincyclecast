package com.spincyclecast.hub

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.VibratorManager
import com.spincyclecast.hub.ride.RideAlerter
import com.spincyclecast.hub.telemetry.TelemetryDevice

/**
 * The rider's warning when the bike or HR Strap goes Signal Lost: a vibration and a short
 * tone. It is owned by the app rather than the Ride Screen, so it still fires
 * while the screen is locked or another app is in front.
 */
class AndroidRideAlerter(context: Context) : RideAlerter {
    private val context = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun signalLost(devices: Set<TelemetryDevice>) {
        vibrate()
        beep()
    }

    private fun vibrate() {
        val vibrator = context.getSystemService(VibratorManager::class.java)?.defaultVibrator ?: return
        vibrator.vibrate(VibrationEffect.createOneShot(VIBRATION_MILLIS, VibrationEffect.DEFAULT_AMPLITUDE))
    }

    private fun beep() {
        val tone = try {
            ToneGenerator(AudioManager.STREAM_NOTIFICATION, TONE_VOLUME)
        } catch (_: RuntimeException) {
            return
        }
        tone.startTone(ToneGenerator.TONE_PROP_BEEP2, TONE_MILLIS)
        mainHandler.postDelayed({ tone.release() }, TONE_MILLIS + RELEASE_DELAY_MILLIS)
    }

    private companion object {
        const val VIBRATION_MILLIS = 500L
        const val TONE_VOLUME = 100
        const val TONE_MILLIS = 400
        const val RELEASE_DELAY_MILLIS = 100L
    }
}
