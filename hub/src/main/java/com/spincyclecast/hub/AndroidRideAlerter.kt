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
 * The rider's alerts, each a vibration and a short tone: one when the bike or HR
 * Strap goes Signal Lost, another when a ride ends itself. It is owned by the app
 * rather than the Ride Screen, so it still fires while the screen is locked or
 * another app is in front.
 */
class AndroidRideAlerter(context: Context) : RideAlerter {
    private val context = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun signalLost(devices: Set<TelemetryDevice>) {
        vibrate(VibrationEffect.createOneShot(SIGNAL_LOST_VIBRATION_MILLIS, VibrationEffect.DEFAULT_AMPLITUDE))
        beep(ToneGenerator.TONE_PROP_BEEP2, SIGNAL_LOST_TONE_MILLIS)
    }

    override fun plannedLengthReached() {
        vibrate(VibrationEffect.createWaveform(PLANNED_LENGTH_VIBRATION_MILLIS, NO_REPEAT))
        beep(ToneGenerator.TONE_CDMA_CONFIRM, PLANNED_LENGTH_TONE_MILLIS)
    }

    private fun vibrate(effect: VibrationEffect) {
        val vibrator = context.getSystemService(VibratorManager::class.java)?.defaultVibrator ?: return
        vibrator.vibrate(effect)
    }

    private fun beep(toneType: Int, millis: Int) {
        val tone = try {
            ToneGenerator(AudioManager.STREAM_NOTIFICATION, TONE_VOLUME)
        } catch (_: RuntimeException) {
            return
        }
        tone.startTone(toneType, millis)
        mainHandler.postDelayed({ tone.release() }, millis + RELEASE_DELAY_MILLIS)
    }

    private companion object {
        const val SIGNAL_LOST_VIBRATION_MILLIS = 500L
        const val SIGNAL_LOST_TONE_MILLIS = 400

        /** Three pulses, the last long: off and on times in turn. */
        val PLANNED_LENGTH_VIBRATION_MILLIS = longArrayOf(0, 150, 100, 150, 100, 600)
        const val PLANNED_LENGTH_TONE_MILLIS = 800
        const val NO_REPEAT = -1
        const val TONE_VOLUME = 100
        const val RELEASE_DELAY_MILLIS = 100L
    }
}
