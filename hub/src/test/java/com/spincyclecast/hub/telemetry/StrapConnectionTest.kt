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
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

/**
 * The Ride Hub's one connection to the HR Strap, against a fake BLE radio:
 * finding the strap by its Heart Rate service, remembering it, listening for
 * it before connecting and reconnecting, its battery level, forgetting it and the Bluetooth permission.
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
    fun `a remembered strap is listened for and connected to as soon as it is heard`() = runTest {
        rememberStrapInRange()
        radio.setAwake(STRAP, awake = false)
        val strap = strapConnection()
        backgroundScope.launch { strap.keepConnected() }
        advanceTimeBy(3_000)
        assertNull(radio.connectedTo)

        radio.setAwake(STRAP, awake = true)
        runCurrent()

        assertEquals(STRAP, radio.connectedTo)
        assertEquals(1, radio.scans)
        assertFalse(radio.scanning, "the listen stops once the strap is heard")
    }

    @Test
    fun `a remembered strap that isn't heard is still connected to after about ten seconds`() = runTest {
        rememberStrapInRange()
        radio.devices.value = radio.devices.value.map { it.copy(advertising = false) }
        val strap = strapConnection()
        backgroundScope.launch { strap.keepConnected() }

        advanceTimeBy(9_000)
        assertNull(radio.connectedTo, "still listening")
        advanceTimeBy(2_000)

        assertEquals(STRAP, radio.connectedTo)
        assertFalse(radio.scanning)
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

        assertEquals(3, radio.scans, "the search that failed, the one that found it, and the listen before connecting")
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

        assertEquals(3, radio.scans, "the listen for the old strap, the search, and the listen for the new one")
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

    @Test
    fun `a listen that fails or ends early doesn't stop the try or the retries`() = runTest {
        rememberStrapInRange()
        radio.setAwake(STRAP, awake = false)
        radio.failingScans = 1
        radio.endingScans = 1
        val strap = strapConnection()
        backgroundScope.launch { strap.keepConnected() }

        // Two tries, neither waiting out a listen, then one that listens.
        advanceTimeBy(5_000)
        assertEquals(3, radio.scans)
        radio.setAwake(STRAP, awake = true)
        runCurrent()

        assertEquals(STRAP, radio.connectedTo)
    }

    @Test
    fun `a listen that fails still lets the strap be connected to at once`() = runTest {
        rememberStrapInRange()
        radio.failingScans = 1
        val strap = strapConnection()
        backgroundScope.launch { strap.keepConnected() }
        runCurrent()

        assertEquals(STRAP, radio.connectedTo)
    }

    @Test
    fun `after the link drops the strap is listened for again before it is connected to`() = runTest {
        rememberStrapInRange()
        val strap = strapConnection()
        backgroundScope.launch { strap.keepConnected() }
        runCurrent()
        radio.devices.value = radio.devices.value.map { it.copy(advertising = false) }

        radio.dropLink()
        advanceTimeBy(5_000)
        assertEquals(2, radio.scans)
        assertNull(radio.connectedTo, "still listening")
        advanceTimeBy(8_000)

        assertEquals(STRAP, radio.connectedTo)
    }

    @Test
    fun `while a strap is remembered another strap is neither connected to nor remembered`() = runTest {
        settings.rememberedStrap.value = RememberedStrap(STRAP, "R+2.0 2204")
        radio.devices.value = listOf(FakeStrapRadio.Device(NEW_STRAP, "Polar H10"))
        val strap = strapConnection()
        backgroundScope.launch { strap.keepConnected() }

        advanceTimeBy(60_000)

        assertNull(radio.connectedTo)
        assertEquals(RememberedStrap(STRAP, "R+2.0 2204"), settings.rememberedStrap.value)
    }

    @Test
    fun `the listen stops when nothing needs the strap any more`() = runTest {
        settings.rememberedStrap.value = RememberedStrap(STRAP, "R+2.0 2204")
        val strap = strapConnection()
        val watching = backgroundScope.launch { strap.watch().collect {} }
        runCurrent()
        assertTrue(radio.scanning)

        watching.cancel()
        advanceTimeBy(6_000)

        assertFalse(radio.scanning)
        val scans = radio.scans
        advanceTimeBy(60_000)
        assertEquals(scans, radio.scans)
    }

    @Test
    fun `a strap that isn't heard and then can't be connected to is said not to be found until it connects`() = runTest {
        rememberStrapInRange()
        radio.setAwake(STRAP, awake = false)
        val strap = strapConnection()
        val statuses = mutableListOf<StrapStatus>()
        backgroundScope.launch { strap.watch().collect { statuses += it } }

        advanceTimeBy(9_000)
        assertEquals(StrapStatus.Connecting(RememberedStrap(STRAP, "R+2.0 2204")), strap.status.value)
        advanceTimeBy(51_000)
        radio.setAwake(STRAP, awake = true)
        runCurrent()

        assertEquals(
            listOf(
                StrapStatus.Idle,
                StrapStatus.Connecting(RememberedStrap(STRAP, "R+2.0 2204")),
                StrapStatus.NotFound(RememberedStrap(STRAP, "R+2.0 2204")),
                StrapStatus.Connected(RememberedStrap(STRAP, "R+2.0 2204"), batteryPercent = 82),
            ),
            statuses,
        )
    }

    @Test
    fun `a strap that is heard but can't be connected to is still being connected to`() = runTest {
        rememberStrapInRange()
        radio.devices.value = radio.devices.value.map { it.copy(connectable = false) }
        val strap = strapConnection()
        backgroundScope.launch { strap.keepConnected() }

        advanceTimeBy(60_000)

        assertEquals(StrapStatus.Connecting(RememberedStrap(STRAP, "R+2.0 2204")), strap.status.value)
    }

    @Test
    fun `a strap that connected is reconnecting, not missing, until a listen and a try have failed again`() = runTest {
        rememberStrapInRange()
        radio.setAwake(STRAP, awake = false)
        val strap = strapConnection()
        backgroundScope.launch { strap.keepConnected() }
        advanceTimeBy(15_000)
        radio.setAwake(STRAP, awake = true)
        runCurrent()

        radio.setAwake(STRAP, awake = false)
        radio.dropLink()
        advanceTimeBy(5_000)
        assertEquals(StrapStatus.Connecting(RememberedStrap(STRAP, "R+2.0 2204")), strap.status.value)
        advanceTimeBy(10_000)

        assertEquals(StrapStatus.NotFound(RememberedStrap(STRAP, "R+2.0 2204")), strap.status.value)
    }

    @Test
    fun `Bluetooth turned off during a listen is waited for, and the strap is listened for again`() = runTest {
        rememberStrapInRange()
        radio.devices.value = radio.devices.value.map { it.copy(advertising = false) }
        val strap = strapConnection()
        backgroundScope.launch { strap.keepConnected() }
        advanceTimeBy(3_000)

        radio.readiness = RadioReadiness.BluetoothOff
        advanceTimeBy(8_000)
        assertEquals(StrapStatus.BluetoothOff, strap.status.value)
        assertNull(radio.connectedTo, "nothing is tried with Bluetooth off")

        radio.readiness = RadioReadiness.Ready
        advanceTimeBy(1_500)
        assertEquals(2, radio.scans)
        assertNull(radio.connectedTo, "listening again, as a restart is what loses the address type")
        advanceTimeBy(10_000)

        assertEquals(STRAP, radio.connectedTo)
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
