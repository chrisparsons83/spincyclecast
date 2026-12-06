package com.spincyclecast.hub.telemetry

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow

/**
 * A BLE neighbourhood for tests: devices in range, a bike that can be asleep,
 * in proprietary-only mode or dropping its link, scans that fail, and Indoor Bike Data frames
 * sent on demand.
 */
class FakeBikeRadio(var readiness: RadioReadiness = RadioReadiness.Ready) : BikeRadio {

    data class Device(val address: String, val name: String, val servesFtms: Boolean = true, val awake: Boolean = true)

    /** The devices in range; a scan hears every one, whatever its name. */
    val devices = MutableStateFlow<List<Device>>(emptyList())

    /** How many of the next scans fail, as the platform's scanner sometimes does. */
    var failingScans = 0

    /** How many scans have run. */
    var scans = 0
        private set

    /** The address of the link that is up, if any. */
    var connectedTo: String? = null
        private set

    private var link: Channel<ByteArray>? = null

    override fun readiness(): RadioReadiness = readiness

    override fun scan(name: String): Flow<FoundDevice> = flow {
        scans++
        if (failingScans > 0) {
            failingScans--
            throw IllegalStateException("BLE scan failed")
        }
        devices.collect { inRange -> for (device in inRange) emit(FoundDevice(device.address, device.name)) }
    }

    override fun connect(address: String): Flow<BikeLinkEvent> = flow {
        val device = devices.value.find { it.address == address && it.awake } ?: return@flow
        val frames = Channel<ByteArray>(Channel.UNLIMITED)
        link = frames
        connectedTo = address
        try {
            emit(BikeLinkEvent.Connected(device.servesFtms))
            // Until dropped; then the flow ends, as a lost link does.
            for (frame in frames) emit(BikeLinkEvent.IndoorBikeDataFrame(frame))
        } finally {
            link = null
            connectedTo = null
        }
    }

    /** Sends one Indoor Bike Data notification over the link that is up. */
    fun send(frame: ByteArray) {
        checkNotNull(link) { "no bike link is up" }.trySend(frame)
    }

    /** Drops the link, as a bike going out of range or to sleep does. */
    fun dropLink() {
        link?.close()
    }

    fun setAwake(address: String, awake: Boolean) {
        devices.value = devices.value.map { if (it.address == address) it.copy(awake = awake) else it }
    }
}
