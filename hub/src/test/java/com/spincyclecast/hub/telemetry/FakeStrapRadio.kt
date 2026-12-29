package com.spincyclecast.hub.telemetry

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow

/**
 * A BLE neighbourhood for tests as the HR Strap sees it: devices in range, a
 * scan that hears only those advertising the Heart Rate service, a strap that
 * isn't being worn, one that can be connected to but isn't heard, scans that
 * fail or end early, and Heart Rate Measurement frames and battery levels sent
 * on demand.
 */
class FakeStrapRadio(var readiness: RadioReadiness = RadioReadiness.Ready) : StrapRadio {

    data class Device(
        val address: String,
        val name: String,
        val servesHeartRate: Boolean = true,
        val awake: Boolean = true,
        /** False for a strap a scan doesn't hear, as one another app is connected to may not be. */
        val advertising: Boolean = true,
        /** False for a strap a scan hears but whose link never comes up. */
        val connectable: Boolean = true,
        /** What the Battery service reports on connecting; null when the strap has no Battery service. */
        val batteryPercent: Int? = null,
    )

    /** The devices in range. */
    val devices = MutableStateFlow<List<Device>>(emptyList())

    /** How many of the next scans fail, as the platform's scanner sometimes does. */
    var failingScans = 0

    /** How many of the next scans end at once, having heard nothing. */
    var endingScans = 0

    /** Whether a scan is running now. */
    var scanning = false
        private set

    /** How many scans have run. */
    var scans = 0
        private set

    /** The address of the link that is up, if any. */
    var connectedTo: String? = null
        private set

    private var link: Channel<ByteArray>? = null

    override fun readiness(): RadioReadiness = readiness

    override fun scan(): Flow<FoundDevice> = flow {
        scans++
        if (failingScans > 0) {
            failingScans--
            throw IllegalStateException("BLE scan failed")
        }
        if (endingScans > 0) {
            endingScans--
            return@flow
        }
        scanning = true
        try {
            // The platform filters on the service, so a scan never hears a device without it.
            devices.collect { inRange ->
                for (device in inRange.filter { it.servesHeartRate && it.awake && it.advertising }) {
                    emit(FoundDevice(device.address, device.name))
                }
            }
        } finally {
            scanning = false
        }
    }

    override fun connect(address: String): Flow<StrapLinkEvent> = flow {
        val device = devices.value.find { it.address == address && it.awake && it.connectable && it.servesHeartRate } ?: return@flow
        val frames = Channel<ByteArray>(Channel.UNLIMITED)
        link = frames
        connectedTo = address
        try {
            emit(StrapLinkEvent.Connected)
            device.batteryPercent?.let { emit(StrapLinkEvent.BatteryLevel(it)) }
            // Until dropped; then the flow ends, as a lost link does.
            for (frame in frames) emit(StrapLinkEvent.HeartRateMeasurementFrame(frame))
        } finally {
            link = null
            connectedTo = null
        }
    }

    /** Sends one Heart Rate Measurement notification of [bpm] (8-bit, contact detected) over the link that is up. */
    fun sendHeartRate(bpm: Int) = sendFrame(byteArrayOf(0x06, bpm.toByte()))

    /** Sends one raw Heart Rate Measurement notification over the link that is up. */
    fun sendFrame(frame: ByteArray) {
        checkNotNull(link) { "no strap link is up" }.trySend(frame)
    }

    /** Drops the link, as a strap going out of range does. */
    fun dropLink() {
        link?.close()
    }

    fun setAwake(address: String, awake: Boolean) = update(address) { copy(awake = awake) }

    /** Changes how the device at [address] behaves. */
    fun update(address: String, change: Device.() -> Device) {
        devices.value = devices.value.map { if (it.address == address) it.change() else it }
    }
}
