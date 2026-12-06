package com.spincyclecast.hub.telemetry

/**
 * The heart rate in one Heart Rate Measurement (`0x2A37`) notification, in
 * bpm (Heart Rate Profile, 3.1). The value is 8 or 16 bits as the flags say;
 * energy expended and RR intervals after it are ignored. A strap that
 * supports sensor contact and reports none (it is off the chest) gives no
 * heart rate, since its value isn't a heartbeat, and neither does a frame too
 * short to hold the value. A value of 0 is no heartbeat either: some straps
 * that don't report contact send it when they are off the chest.
 */
fun parseHeartRateMeasurement(frame: ByteArray): Int? = parseValue(frame)?.takeIf { it > 0 }

private fun parseValue(frame: ByteArray): Int? {
    if (frame.isEmpty()) return null
    val flags = frame[0].toInt() and 0xff
    val wide = flags and VALUE_IS_16_BIT != 0
    val contactSupported = flags and CONTACT_SUPPORTED != 0
    val contactDetected = flags and CONTACT_DETECTED != 0
    if (contactSupported && !contactDetected) return null
    return when {
        wide && frame.size >= 3 -> (frame[1].toInt() and 0xff) or ((frame[2].toInt() and 0xff) shl 8)
        !wide && frame.size >= 2 -> frame[1].toInt() and 0xff
        else -> null
    }
}

private const val VALUE_IS_16_BIT = 0x01
private const val CONTACT_DETECTED = 0x02
private const val CONTACT_SUPPORTED = 0x04
