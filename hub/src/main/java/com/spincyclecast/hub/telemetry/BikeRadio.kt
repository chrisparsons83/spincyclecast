package com.spincyclecast.hub.telemetry

import kotlinx.coroutines.flow.Flow
import java.util.UUID

/**
 * The Ride Hub's only door to the bike over BLE, faked in tests. It is
 * read-only by construction: it can scan, connect and hear FTMS Indoor Bike
 * Data, and has no way to write to the bike, so the FTMS Control Point, the
 * proprietary service and CSC are never touched.
 */
interface BikeRadio {
    /** Whether the radio can scan and connect right now. */
    fun readiness(): RadioReadiness

    /** Devices advertising [name], as they are heard, until cancelled; a name is a hint the platform may filter on. */
    fun scan(name: String): Flow<FoundDevice>

    /**
     * Connects to [address] and, once its services are known, reports
     * [BikeLinkEvent.Connected]. When the bike serves FTMS it subscribes to
     * Indoor Bike Data (`0x2AD2`) alone and reports each frame. The flow ends
     * when the link drops or never comes up; cancelling it disconnects.
     */
    fun connect(address: String): Flow<BikeLinkEvent>
}

enum class RadioReadiness { Ready, PermissionNeeded, BluetoothOff }

/** A device heard in a scan. */
data class FoundDevice(val address: String, val name: String)

sealed interface BikeLinkEvent {
    /**
     * The link is up and its services are known. Without FTMS Indoor Bike
     * Data to subscribe to, the bike is in proprietary-only mode.
     */
    data class Connected(val servesFtms: Boolean) : BikeLinkEvent

    /** One Indoor Bike Data notification, as received. */
    class IndoorBikeDataFrame(val frame: ByteArray) : BikeLinkEvent
}

/** The name the IC Bike SE advertises, which is how it is found. */
const val BIKE_ADVERTISED_NAME = "ICSE"

/** The bike's GATT numbers the Ride Hub uses. */
object Ftms {
    val SERVICE: UUID = bluetoothUuid(0x1826)
    val INDOOR_BIKE_DATA: UUID = bluetoothUuid(0x2AD2)
}

/** The descriptor that turns a characteristic's notifications on, for the bike and the strap alike. */
internal val CLIENT_CHARACTERISTIC_CONFIGURATION: UUID = bluetoothUuid(0x2902)

/** The 128-bit UUID of a 16-bit number the Bluetooth SIG assigned. */
internal fun bluetoothUuid(short: Int): UUID = UUID.fromString("%08x-0000-1000-8000-00805f9b34fb".format(short))
