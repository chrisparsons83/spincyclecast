package com.spincyclecast.hub

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.spincyclecast.hub.settings.DefaultLengths
import com.spincyclecast.hub.settings.HrBand
import com.spincyclecast.hub.settings.MemoryRiderSettings
import com.spincyclecast.hub.settings.RememberedDevice
import com.spincyclecast.hub.storage.RideHubDatabase
import com.spincyclecast.hub.storage.SteadyWattsChangeReason
import com.spincyclecast.hub.telemetry.TestWallClock
import com.spincyclecast.hub.workout.SteadyWattsLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The settings screen's wiring: first use is the Initial change and later edits are ManualEdit. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class RiderSettingsViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), RideHubDatabase::class.java)
        .setQueryCoroutineContext(dispatcher)
        .build()

    @AfterTest
    fun tearDown() {
        database.close()
        Dispatchers.resetMain()
    }

    @Test
    fun `first use logs Initial, a settings edit logs ManualEdit, and the band and lengths follow the rider's settings`() {
        Dispatchers.setMain(dispatcher)
        runTest(dispatcher) {
            val log = SteadyWattsLog(database.steadyWatts(), TestWallClock(testScheduler))
            val settings = MemoryRiderSettings()
            val viewModel = RiderSettingsViewModel(MutableStateFlow(log), settings)
            runCurrent()
            assertEquals(emptyList(), viewModel.steadyWattsChanges.value)

            viewModel.enterSteadyWatts(150)
            runCurrent()
            assertEquals(SteadyWattsChangeReason.Initial, viewModel.steadyWattsChanges.value!!.single().reason)

            viewModel.editSteadyWatts(160)
            runCurrent()
            assertEquals(
                listOf(SteadyWattsChangeReason.ManualEdit, SteadyWattsChangeReason.Initial),
                viewModel.steadyWattsChanges.value!!.map { it.reason },
            )

            viewModel.setHrBand(HrBand(115, 125))
            viewModel.setDefaultLengths(DefaultLengths(enduranceMinutes = 50, otherMinutes = 40))
            runCurrent()
            assertEquals(HrBand(115, 125), viewModel.hrBand.value)
            assertEquals(DefaultLengths(enduranceMinutes = 50, otherMinutes = 40), viewModel.defaultLengths.value)
        }
    }

    @Test
    fun `settings show the remembered bike, and forgetting it clears it`() {
        Dispatchers.setMain(dispatcher)
        runTest(dispatcher) {
            val settings = MemoryRiderSettings()
            settings.rememberedBike.value = RememberedDevice("C4:7F:51:00:12:34", "ICSE")
            val viewModel = RiderSettingsViewModel(MutableStateFlow(null), settings)
            runCurrent()
            assertEquals(RememberedDevice("C4:7F:51:00:12:34", "ICSE"), viewModel.rememberedBike.value)

            viewModel.forgetBike()
            runCurrent()

            assertNull(settings.rememberedBike.value)
            assertNull(viewModel.rememberedBike.value)
        }
    }
}
