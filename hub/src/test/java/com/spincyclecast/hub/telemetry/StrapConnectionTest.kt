package com.spincyclecast.hub.telemetry

import com.spincyclecast.hub.settings.MemoryRiderSettings
import com.spincyclecast.hub.settings.RememberedStrap
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.milliseconds

/**
 * The Ride Hub's one connection to the HR Strap, against a fake BLE radio:
 * finding the strap by its Heart Rate service, remembering and reconnecting
 * to it, its battery level, forgetting it and the Bluetooth permission.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class StrapConnectionTest {

    private val radio = FakeStrapRadio()
    private val settings = MemoryRiderSettings()

    @Test
    fun `on first use the strap is found by its Heart Rate service and remembered`() = runTest {
        radio.devices.value = listOf(
            FakeStrapRadio.Device(WATCH, "Some watch", servesHeartRate = false),
            FakeStrapRadio.Device(STRAP, "R+2.0 2204", batteryPercent = 82),
        )
        val strap = strapConnection()

        backgroundScope.launch { strap.watch().collect {} }
        runCurrent()

        assertEquals(RememberedStrap(STRAP, "R+2.0 2204"), settings.rememberedStrap.value)
        assertEquals(StrapStatus.Connected(RememberedStrap(STRAP, "R+2.0 2204"), batteryPercent = 82), strap.status.value)
    }

    @Test
    fun `a remembered strap is connected to on later rides without scanning`() = runTest {
        rememberStrapInRange()
        val strap = strapConnection()

        backgroundScope.launch { strap.watch().collect {} }
        runCurrent()

        assertEquals(0, radio.scans)
        assertEquals(STRAP, radio.connectedTo)
    }

    @Test
    fun `the battery level is not known until the strap reports it`() = runTest {
        rememberStrapInRange(batteryPercent = null)
        val strap = strapConnection()

        backgroundScope.launch { strap.watch().collect {} }
        runCurrent()

        assertEquals(StrapStatus.Connected(RememberedStrap(STRAP, "R+2.0 2204"), batteryPercent = null), strap.status.value)
    }

    @Test
    fun `heart rates arrive as readings stamped when they were received`() = runTest {
        rememberStrapInRange()
        val strap = strapConnection()
        val readings = mutableListOf<HrReading>()
        backgroundScope.launch { strap.readings.collect { readings += it } }
        backgroundScope.launch { strap.keepConnected() }
        runCurrent()

        advanceTimeBy(1_000)
        radio.sendHeartRate(124)
        runCurrent()
        advanceTimeBy(1_000)
        radio.sendHeartRate(126)
        runCurrent()

        assertEquals(listOf(HrReading(1_000.milliseconds, 124), HrReading(2_000.milliseconds, 126)), readings)
    }

    @Test
    fun `a strap off the chest gives no reading, so the rider is told the signal is lost`() = runTest {
        rememberStrapInRange()
        val strap = strapConnection()
        val readings = mutableListOf<HrReading>()
        backgroundScope.launch { strap.readings.collect { readings += it } }
        backgroundScope.launch { strap.keepConnected() }
        runCurrent()

        radio.sendFrame(byteArrayOf(0x04, 0))
        runCurrent()

        assertEquals(emptyList(), readings)
    }

    @Test
    fun `after the link drops the strap reconnects on its own and readings resume`() = runTest {
        rememberStrapInRange()
        val strap = strapConnection()
        val readings = mutableListOf<HrReading>()
        backgroundScope.launch { strap.readings.collect { readings += it } }
        backgroundScope.launch { strap.keepConnected() }
        runCurrent()

        radio.setAwake(STRAP, awake = false)
        radio.dropLink()
        runCurrent()
        assertEquals(StrapStatus.Connecting(RememberedStrap(STRAP, "R+2.0 2204")), strap.status.value)
        advanceTimeBy(5_000)
        radio.setAwake(STRAP, awake = true)
        advanceTimeBy(5_000)
        radio.sendHeartRate(130)
        runCurrent()

        assertEquals(listOf(HrReading(10_000.milliseconds, 130)), readings)
        assertEquals(StrapStatus.Connected(RememberedStrap(STRAP, "R+2.0 2204"), 82), strap.status.value)
    }

    @Test
    fun `a scan that fails is tried again rather than ending the search`() = runTest {
        radio.devices.value = listOf(FakeStrapRadio.Device(STRAP, "R+2.0 2204"))
        radio.failingScans = 1
        val strap = strapConnection()
        backgroundScope.launch { strap.watch().collect {} }
        runCurrent()
        assertEquals(StrapStatus.Searching, strap.status.value)

        advanceTimeBy(3_000)

        assertEquals(2, radio.scans)
        assertEquals(RememberedStrap(STRAP, "R+2.0 2204"), settings.rememberedStrap.value)
    }

    @Test
    fun `forgetting the strap drops it and scans for one afresh`() = runTest {
        rememberStrapInRange()
        val strap = strapConnection()
        backgroundScope.launch { strap.watch().collect {} }
        runCurrent()
        radio.devices.value = listOf(FakeStrapRadio.Device(NEW_STRAP, "Polar H10"))

        settings.setRememberedStrap(null)
        runCurrent()

        assertEquals(1, radio.scans)
        assertEquals(RememberedStrap(NEW_STRAP, "Polar H10"), settings.rememberedStrap.value)
        assertEquals(NEW_STRAP, radio.connectedTo)
    }

    @Test
    fun `without the Bluetooth permission or with Bluetooth off nothing connects until it is allowed`() = runTest {
        rememberStrapInRange()
        radio.readiness = RadioReadiness.PermissionNeeded
        val strap = strapConnection()
        backgroundScope.launch { strap.watch().collect {} }
        runCurrent()
        assertEquals(StrapStatus.PermissionNeeded, strap.status.value)
        assertNull(radio.connectedTo)

        radio.readiness = RadioReadiness.BluetoothOff
        advanceTimeBy(1_500)
        assertEquals(StrapStatus.BluetoothOff, strap.status.value)

        radio.readiness = RadioReadiness.Ready
        advanceTimeBy(1_500)
        assertEquals(STRAP, radio.connectedTo)
    }

    @Test
    fun `the strap is let go a few seconds after nothing needs it`() = runTest {
        rememberStrapInRange()
        val strap = strapConnection()
        val watching = backgroundScope.launch { strap.watch().collect {} }
        runCurrent()
        assertEquals(STRAP, radio.connectedTo)

        watching.cancel()
        advanceTimeBy(1_000)
        assertEquals(STRAP, radio.connectedTo, "a moment's gap keeps the link")
        advanceTimeBy(5_000)

        assertNull(radio.connectedTo)
        assertEquals(StrapStatus.Idle, strap.status.value)
    }

    private fun rememberStrapInRange(batteryPercent: Int? = 82) {
        radio.devices.value = listOf(FakeStrapRadio.Device(STRAP, "R+2.0 2204", batteryPercent = batteryPercent))
        settings.rememberedStrap.value = RememberedStrap(STRAP, "R+2.0 2204")
    }

    private fun TestScope.strapConnection() =
        StrapConnection(radio, settings, TestClock(testScheduler), backgroundScope)

    private companion object {
        const val STRAP = "E8:11:22:33:44:55"
        const val NEW_STRAP = "E8:11:22:33:44:66"
        const val WATCH = "A0:00:00:00:00:01"
    }
}
