package com.spincyclecast.hub.telemetry

import com.spincyclecast.hub.settings.MemoryRiderSettings
import com.spincyclecast.hub.settings.RememberedBike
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
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

/**
 * The real Telemetry Source against fake BLE radios: readings from the bike
 * found by its `ICSE` name and heart rate from the HR Strap found by its
 * Heart Rate service, each device's Connection Changes as its link drops and
 * comes back, proprietary-only mode, needing the bike but not the strap to
 * start a ride. The connections themselves are in [BikeConnectionTest] and
 * [StrapConnectionTest].
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RealTelemetrySourceTest {

    private val radio = FakeBikeRadio()
    private val strapRadio = FakeStrapRadio()
    private val settings = MemoryRiderSettings()

    @Test
    fun `on first use the bike is found by its ICSE name, remembered and its readings arrive`() = runTest {
        radio.devices.value = listOf(
            FakeBikeRadio.Device(STRAP, "R+2.0 2204"),
            FakeBikeRadio.Device(BIKE, "ICSE"),
        )
        val bike = bikeConnection()
        val events = record(RealTelemetrySource(bike, strapConnection(), TestClock(testScheduler)))

        advanceTimeBy(2_000)
        runCurrent()
        radio.send(FRAME_66_RPM_12_20_W)
        runCurrent()

        assertEquals(RememberedBike(BIKE, "ICSE"), settings.rememberedBike.value)
        assertEquals(BikeStatus.Connected(RememberedBike(BIKE, "ICSE")), bike.status.value)
        assertEquals(
            listOf(
                ConnectionChange(0.milliseconds, TelemetryDevice.Bike, ConnectionState.Connected),
                BikeReading(2_000.milliseconds, watts = 20, cadenceRpm = 66.0, resistance = 12),
            ),
            events,
        )
    }

    @Test
    fun `after the link drops the bike reconnects on its own and its readings resume`() = runTest {
        rememberBikeInRange()
        val events = record(RealTelemetrySource(bikeConnection(), strapConnection(), TestClock(testScheduler)))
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
        settings.rememberedBike.value = RememberedBike(BIKE, "ICSE")
        val bike = bikeConnection()
        val source = RealTelemetrySource(bike, strapConnection(), TestClock(testScheduler))
        val events = record(source)
        runCurrent()

        assertEquals(BikeStatus.ProprietaryOnly(RememberedBike(BIKE, "ICSE")), bike.status.value)
        assertEquals(emptyList(), events, "the bike stays Disconnected for the ride")
        assertFalse(source.readyToStart(), "a ride can't start on it")
    }

    @Test
    fun `a ride can start only with the bike connected`() = runTest {
        rememberBikeInRange()
        radio.setAwake(BIKE, awake = false)
        val source = RealTelemetrySource(bikeConnection(), strapConnection(), TestClock(testScheduler))
        record(source)
        runCurrent()
        assertFalse(source.readyToStart())

        radio.setAwake(BIKE, awake = true)
        advanceTimeBy(3_000)
        runCurrent()
        assertTrue(source.readyToStart())
    }

    @Test
    fun `the strap is found by its Heart Rate service, remembered, and its heart rate arrives alongside the bike`() =
        runTest {
            rememberBikeInRange()
            strapRadio.devices.value = listOf(
                FakeStrapRadio.Device("A0:00:00:00:00:01", "Some watch", servesHeartRate = false),
                FakeStrapRadio.Device(STRAP, "R+2.0 2204"),
            )
            val events = record(RealTelemetrySource(bikeConnection(), strapConnection(), TestClock(testScheduler)))
            advanceTimeBy(1_000)
            runCurrent()

            strapRadio.sendHeartRate(124)
            radio.send(FRAME_66_RPM_12_20_W)
            runCurrent()

            assertEquals(RememberedStrap(STRAP, "R+2.0 2204"), settings.rememberedStrap.value)
            assertEquals(
                listOf(
                    ConnectionChange(0.milliseconds, TelemetryDevice.Bike, ConnectionState.Connected),
                    ConnectionChange(0.milliseconds, TelemetryDevice.HrStrap, ConnectionState.Connected),
                    HrReading(1_000.milliseconds, 124),
                    BikeReading(1_000.milliseconds, watts = 20, cadenceRpm = 66.0, resistance = 12),
                ),
                events,
            )
        }

    @Test
    fun `after the strap's link drops it reconnects on its own and heart rate resumes`() = runTest {
        rememberBikeInRange()
        rememberStrapInRange()
        val events = record(RealTelemetrySource(bikeConnection(), strapConnection(), TestClock(testScheduler)))
        runCurrent()

        strapRadio.setAwake(STRAP, awake = false)
        strapRadio.dropLink()
        advanceTimeBy(5_000)
        strapRadio.setAwake(STRAP, awake = true)
        advanceTimeBy(5_000)
        runCurrent()
        strapRadio.sendHeartRate(131)
        runCurrent()

        assertEquals(
            listOf(ConnectionState.Connected, ConnectionState.Disconnected, ConnectionState.Connected),
            events.filterIsInstance<ConnectionChange>().filter { it.device == TelemetryDevice.HrStrap }.map { it.state },
        )
        assertEquals(HrReading(10_000.milliseconds, 131), events.filterIsInstance<HrReading>().last())
    }

    @Test
    fun `the strap is optional, so without one the bike's ride starts and no heart rate arrives`() = runTest {
        rememberBikeInRange()
        val source = RealTelemetrySource(bikeConnection(), strapConnection(), TestClock(testScheduler))
        val events = record(source)
        advanceTimeBy(10_000)
        runCurrent()
        radio.send(FRAME_66_RPM_12_20_W)
        runCurrent()

        assertTrue(source.readyToStart(), "a ride never waits for the strap")
        assertEquals(
            listOf(TelemetryDevice.Bike),
            events.filterIsInstance<ConnectionChange>().map { it.device },
            "the strap never reports a connection",
        )
        assertEquals(emptyList(), events.filterIsInstance<HrReading>())
        assertEquals(1, events.filterIsInstance<BikeReading>().size, "the bike's readings still arrive")
    }

    @Test
    fun `while the remembered strap can't be found the bike's ride starts and no heart rate arrives`() = runTest {
        rememberBikeInRange()
        settings.rememberedStrap.value = RememberedStrap(STRAP, "R+2.0 2204")
        val strap = strapConnection()
        val source = RealTelemetrySource(bikeConnection(), strap, TestClock(testScheduler))
        val events = record(source)
        advanceTimeBy(15_000)
        runCurrent()
        radio.send(FRAME_66_RPM_12_20_W)
        runCurrent()

        assertEquals(StrapStatus.NotFound(RememberedStrap(STRAP, "R+2.0 2204")), strap.status.value)
        assertTrue(source.readyToStart(), "a ride never waits for the strap")
        assertEquals(emptyList(), events.filterIsInstance<HrReading>())
        assertEquals(1, events.filterIsInstance<BikeReading>().size, "the bike's readings still arrive")
    }

    private fun rememberStrapInRange() {
        strapRadio.devices.value = listOf(FakeStrapRadio.Device(STRAP, "R+2.0 2204"))
        settings.rememberedStrap.value = RememberedStrap(STRAP, "R+2.0 2204")
    }

    private fun rememberBikeInRange() {
        radio.devices.value = listOf(FakeBikeRadio.Device(BIKE, "ICSE"))
        settings.rememberedBike.value = RememberedBike(BIKE, "ICSE")
    }

    private fun TestScope.bikeConnection() =
        BikeConnection(radio, settings, TestClock(testScheduler), backgroundScope)

    private fun TestScope.strapConnection() =
        StrapConnection(strapRadio, settings, TestClock(testScheduler), backgroundScope)

    /** Collects [source]'s events for the rest of the test. */
    private fun TestScope.record(source: TelemetrySource): List<TelemetryEvent> {
        val events = mutableListOf<TelemetryEvent>()
        backgroundScope.launch { source.events.collect { events += it } }
        return events
    }

    private companion object {
        const val BIKE = "C4:7F:51:00:12:34"
        const val STRAP = "E8:11:22:33:44:55"

        /** Captured on an IC Bike SE: 66 rpm, resistance 12, 20 W. */
        val FRAME_66_RPM_12_20_W = byteArrayOf(
            0xfe, 0x09, 0x2f, 0x05, 0x0b, 0x04, 0x84, 0x00, 0x6d, 0x00, 0xb9, 0x01, 0x00,
            0x0c, 0x00, 0x14, 0x00, 0x0f, 0x00, 0x02, 0x00, 0x55, 0x00, 0x01, 0x99, 0x00,
        )

        private fun byteArrayOf(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }
    }
}
