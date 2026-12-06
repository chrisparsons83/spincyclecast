package com.spincyclecast.hub.telemetry

import com.spincyclecast.hub.settings.MemoryRiderSettings
import com.spincyclecast.hub.settings.RememberedDevice
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

/**
 * The real Telemetry Source's bike half, against a fake BLE radio: finding
 * the bike by its `ICSE` name, remembering it, reconnecting after dropouts,
 * proprietary-only mode and forgetting the bike.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RealTelemetrySourceTest {

    private val radio = FakeBikeRadio()
    private val settings = MemoryRiderSettings()

    @Test
    fun `on first use the bike is found by its ICSE name, remembered and its readings arrive`() = runTest {
        radio.devices.value = listOf(
            FakeBikeRadio.Device(STRAP, "R+2.0 2204"),
            FakeBikeRadio.Device(BIKE, "ICSE"),
        )
        val bike = bikeConnection()
        val events = record(RealTelemetrySource(bike, TestClock(testScheduler)))

        advanceTimeBy(2_000)
        runCurrent()
        radio.send(FRAME_66_RPM_12_20_W)
        runCurrent()

        assertEquals(RememberedDevice(BIKE, "ICSE"), settings.rememberedBike.value)
        assertEquals(BikeStatus.Connected(RememberedDevice(BIKE, "ICSE")), bike.status.value)
        assertEquals(
            listOf(
                ConnectionChange(0.milliseconds, TelemetryDevice.Bike, ConnectionState.Connected),
                BikeReading(2_000.milliseconds, watts = 20, cadenceRpm = 66.0, resistance = 12),
            ),
            events,
        )
    }

    @Test
    fun `a remembered bike is connected to on later rides without scanning`() = runTest {
        radio.devices.value = listOf(FakeBikeRadio.Device(BIKE, "ICSE"))
        settings.rememberedBike.value = RememberedDevice(BIKE, "ICSE")
        val bike = bikeConnection()

        record(RealTelemetrySource(bike, TestClock(testScheduler)))
        runCurrent()

        assertEquals(0, radio.scans)
        assertEquals(BIKE, radio.connectedTo)
        assertEquals(BikeStatus.Connected(RememberedDevice(BIKE, "ICSE")), bike.status.value)
    }

    @Test
    fun `after a dropout the bike reconnects on its own and its readings resume`() = runTest {
        rememberBikeInRange()
        val events = record(RealTelemetrySource(bikeConnection(), TestClock(testScheduler)))
        runCurrent()

        radio.setAwake(BIKE, awake = false)
        radio.dropLink()
        advanceTimeBy(5_000)
        radio.setAwake(BIKE, awake = true)
        advanceTimeBy(5_000)
        runCurrent()
        radio.send(FRAME_66_RPM_12_20_W)
        runCurrent()

        assertEquals(
            listOf(ConnectionState.Connected, ConnectionState.Disconnected, ConnectionState.Connected),
            events.filterIsInstance<ConnectionChange>().map { it.state },
        )
        assertEquals(BikeReading(10_000.milliseconds, 20, 66.0, 12), events.last())
    }

    @Test
    fun `a bike connected without FTMS is in proprietary-only mode and gives no readings`() = runTest {
        radio.devices.value = listOf(FakeBikeRadio.Device(BIKE, "ICSE", servesFtms = false))
        settings.rememberedBike.value = RememberedDevice(BIKE, "ICSE")
        val bike = bikeConnection()
        val source = RealTelemetrySource(bike, TestClock(testScheduler))
        val events = record(source)
        runCurrent()

        assertEquals(BikeStatus.ProprietaryOnly(RememberedDevice(BIKE, "ICSE")), bike.status.value)
        assertEquals(emptyList(), events, "the bike stays Disconnected for the ride")
        assertFalse(source.readyToStart(), "a ride can't start on it")
    }

    @Test
    fun `a ride can start only with the bike connected`() = runTest {
        rememberBikeInRange()
        radio.setAwake(BIKE, awake = false)
        val source = RealTelemetrySource(bikeConnection(), TestClock(testScheduler))
        record(source)
        runCurrent()
        assertFalse(source.readyToStart())

        radio.setAwake(BIKE, awake = true)
        advanceTimeBy(3_000)
        runCurrent()
        assertTrue(source.readyToStart())
    }

    @Test
    fun `forgetting the bike drops it and scans for one afresh`() = runTest {
        rememberBikeInRange()
        val bike = bikeConnection()
        backgroundScope.launch { bike.watch().collect {} }
        runCurrent()
        radio.devices.value = listOf(FakeBikeRadio.Device(NEW_BIKE, "ICSE"))

        settings.setRememberedBike(null)
        runCurrent()

        assertEquals(1, radio.scans)
        assertEquals(RememberedDevice(NEW_BIKE, "ICSE"), settings.rememberedBike.value)
        assertEquals(NEW_BIKE, radio.connectedTo)
    }

    @Test
    fun `without the Bluetooth permission or with Bluetooth off the rider is told, and it connects once allowed`() =
        runTest {
            rememberBikeInRange()
            radio.readiness = RadioReadiness.PermissionNeeded
            val bike = bikeConnection()
            backgroundScope.launch { bike.watch().collect {} }
            runCurrent()
            assertEquals(BikeStatus.PermissionNeeded, bike.status.value)

            radio.readiness = RadioReadiness.BluetoothOff
            advanceTimeBy(1_500)
            assertEquals(BikeStatus.BluetoothOff, bike.status.value)

            radio.readiness = RadioReadiness.Ready
            advanceTimeBy(1_500)
            assertEquals(BikeStatus.Connected(RememberedDevice(BIKE, "ICSE")), bike.status.value)
        }

    @Test
    fun `the bike is let go a few seconds after nothing needs it`() = runTest {
        rememberBikeInRange()
        val bike = bikeConnection()
        val watching = backgroundScope.launch { bike.watch().collect {} }
        runCurrent()
        assertEquals(BIKE, radio.connectedTo)

        watching.cancel()
        advanceTimeBy(1_000)
        assertEquals(BIKE, radio.connectedTo, "a moment's gap keeps the link")
        advanceTimeBy(5_000)

        assertNull(radio.connectedTo)
        assertEquals(BikeStatus.Idle, bike.status.value)
    }

    private fun rememberBikeInRange() {
        radio.devices.value = listOf(FakeBikeRadio.Device(BIKE, "ICSE"))
        settings.rememberedBike.value = RememberedDevice(BIKE, "ICSE")
    }

    private fun TestScope.bikeConnection() =
        BikeConnection(radio, settings, TestClock(testScheduler), backgroundScope)

    /** Collects [source]'s events for the rest of the test. */
    private fun TestScope.record(source: TelemetrySource): List<TelemetryEvent> {
        val events = mutableListOf<TelemetryEvent>()
        backgroundScope.launch { source.events.collect { events += it } }
        return events
    }

    private companion object {
        const val BIKE = "C4:7F:51:00:12:34"
        const val STRAP = "E8:11:22:33:44:55"
        const val NEW_BIKE = "C4:7F:51:00:56:78"

        /** Captured on an IC Bike SE: 66 rpm, resistance 12, 20 W. */
        val FRAME_66_RPM_12_20_W = byteArrayOf(
            0xfe, 0x09, 0x2f, 0x05, 0x0b, 0x04, 0x84, 0x00, 0x6d, 0x00, 0xb9, 0x01, 0x00,
            0x0c, 0x00, 0x14, 0x00, 0x0f, 0x00, 0x02, 0x00, 0x55, 0x00, 0x01, 0x99, 0x00,
        )

        private fun byteArrayOf(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }
    }
}
