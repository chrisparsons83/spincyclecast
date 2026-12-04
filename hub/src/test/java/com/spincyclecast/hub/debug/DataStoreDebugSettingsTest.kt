package com.spincyclecast.hub.debug

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class DataStoreDebugSettingsTest {

    private val file = File.createTempFile("debug-settings", ".preferences_pb").also { it.delete() }

    @AfterTest
    fun tearDown() {
        file.delete()
        File(file.path + ".tmp").delete()
    }

    @Test
    fun `the chosen Telemetry Source is written to and read from DataStore`() = runTest {
        val settings = DataStoreDebugSettings(
            PreferenceDataStoreFactory.create(scope = backgroundScope) { file },
        )

        settings.setTelemetrySource(TelemetrySourceChoice.Replay(7))
        assertEquals(TelemetrySourceChoice.Replay(7), settings.telemetrySource.first())

        settings.setTelemetrySource(TelemetrySourceChoice.Real)
        assertEquals(TelemetrySourceChoice.Real, settings.telemetrySource.first())

        settings.setTelemetrySource(TelemetrySourceChoice.Simulated)
        assertEquals(TelemetrySourceChoice.Simulated, settings.telemetrySource.first())
    }
}
