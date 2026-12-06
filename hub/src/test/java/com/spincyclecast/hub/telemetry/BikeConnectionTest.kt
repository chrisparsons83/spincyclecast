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
import kotlin.test.assertNull

/**
 * The Ride Hub's one connection to the bike, against a fake BLE radio:
 * connecting to the remembered bike, scanning again when a scan fails,
 * forgetting the bike, the Bluetooth permission and letting the bike go.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class BikeConnectionTest {

    private val radio = FakeBikeRadio()
    private val settings = MemoryRiderSettings()

    @Test
    fun `a remembered bike is connected to on later rides without scanning`() = runTest {
        radio.devices.value = listOf(FakeBikeRadio.Device(BIKE, "ICSE"))
        settings.rememberedBike.value = RememberedDevice(BIKE, "ICSE")
        val bike = bikeConnection()

        backgroundScope.launch { bike.watch().collect {} }
        runCurrent()

        assertEquals(0, radio.scans)
        assertEquals(BIKE, radio.connectedTo)
        assertEquals(BikeStatus.Connected(RememberedDevice(BIKE, "ICSE")), bike.status.value)
    }

    @Test
    fun `a scan that fails is tried again rather than ending the connection`() = runTest {
        radio.devices.value = listOf(FakeBikeRadio.Device(BIKE, "ICSE"))
        radio.failingScans = 1
        val bike = bikeConnection()
        backgroundScope.launch { bike.watch().collect {} }
        runCurrent()
        assertEquals(BikeStatus.Searching, bike.status.value)

        advanceTimeBy(3_000)

        assertEquals(2, radio.scans)
        assertEquals(BikeStatus.Connected(RememberedDevice(BIKE, "ICSE")), bike.status.value)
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

    private companion object {
        const val BIKE = "C4:7F:51:00:12:34"
        const val NEW_BIKE = "C4:7F:51:00:56:78"
    }
}
