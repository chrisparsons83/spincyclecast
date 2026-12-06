package com.spincyclecast.hub.telemetry

import kotlinx.coroutines.flow.Flow
import java.util.UUID

/**
 * The Ride Hub's only door to the HR Strap over BLE, faked in tests. Like
 * [BikeRadio] it is read-only by construction: it can scan, connect, hear
 * Heart Rate Measurement and read the battery level, and has no write
 * operation at all.
 */
interface StrapRadio {
    /** Whether the radio can scan and connect right now. */
    fun readiness(): RadioReadiness

    /** Devices heard advertising the Heart Rate service (`0x180D`), until cancelled. */
    fun scan(): Flow<FoundDevice>

    /**
     * Connects to [address] and, once the strap's Heart Rate Measurement
     * notifications are on, reports [StrapLinkEvent.Connected], then each
     * frame as it arrives. When the strap serves the Battery service
     * (`0x180F`) its level is read once and reported. The flow ends when the
     * link drops or never comes up; cancelling it disconnects.
     */
    fun connect(address: String): Flow<StrapLinkEvent>
}

sealed interface StrapLinkEvent {
    /** The link is up and Heart Rate Measurement notifications are on. */
    data object Connected : StrapLinkEvent

    /** One Heart Rate Measurement notification, as received. */
    class HeartRateMeasurementFrame(val frame: ByteArray) : StrapLinkEvent

    /** The battery level the strap reported, 0–100. */
    data class BatteryLevel(val percent: Int) : StrapLinkEvent
}

/** The HR Strap's GATT numbers the Ride Hub uses. */
object HeartRate {
    val SERVICE: UUID = bluetoothUuid(0x180D)
    val MEASUREMENT: UUID = bluetoothUuid(0x2A37)
    val BATTERY_SERVICE: UUID = bluetoothUuid(0x180F)
    val BATTERY_LEVEL: UUID = bluetoothUuid(0x2A19)
}
