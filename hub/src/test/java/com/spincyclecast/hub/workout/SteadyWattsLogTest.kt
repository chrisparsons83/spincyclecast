package com.spincyclecast.hub.workout

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.spincyclecast.hub.storage.RideHubDatabase
import com.spincyclecast.hub.storage.SteadyWattsChange
import com.spincyclecast.hub.storage.SteadyWattsChangeReason
import com.spincyclecast.hub.telemetry.TestWallClock
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.days

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class SteadyWattsLogTest {

    private val dispatcher = StandardTestDispatcher()
    private val database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), RideHubDatabase::class.java)
        .setQueryCoroutineContext(dispatcher)
        .build()

    @AfterTest
    fun closeDatabase() = database.close()

    @Test
    fun `Steady Watts is unset until first entered, and every change is logged with the latest as the current value`() = runTest(dispatcher) {
        val log = SteadyWattsLog(database.steadyWatts(), TestWallClock(testScheduler))
        assertNull(log.current())

        log.change(150, SteadyWattsChangeReason.Initial)
        advanceTimeBy(2.days)
        log.change(160, SteadyWattsChangeReason.ManualEdit)

        assertEquals(160, log.current())
        assertEquals(
            listOf(
                SteadyWattsChange(2, Instant.parse("2026-12-05T18:40:00Z"), 150, 160, SteadyWattsChangeReason.ManualEdit),
                SteadyWattsChange(1, Instant.parse("2026-12-03T18:40:00Z"), null, 150, SteadyWattsChangeReason.Initial),
            ),
            log.changes.first(),
        )
    }

    @Test
    fun `setting Steady Watts to its current value is not a change`() = runTest(dispatcher) {
        val log = SteadyWattsLog(database.steadyWatts(), TestWallClock(testScheduler))
        log.change(150, SteadyWattsChangeReason.Initial)

        log.change(150, SteadyWattsChangeReason.ManualEdit)

        assertEquals(1, log.changes.first().size)
    }
}
