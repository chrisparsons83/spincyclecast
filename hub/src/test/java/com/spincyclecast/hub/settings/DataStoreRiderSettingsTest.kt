package com.spincyclecast.hub.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.spincyclecast.hub.storage.WorkoutFamily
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
class DataStoreRiderSettingsTest {

    private val file = File.createTempFile("rider-settings", ".preferences_pb").also { it.delete() }

    @AfterTest
    fun tearDown() {
        file.delete()
        File(file.path + ".tmp").delete()
    }

    @Test
    fun `until changed, the Endurance HR band is 120 to 130 bpm and rides default to 60 minutes for Endurance and 45 for the rest`() = runTest {
        val settings = DataStoreRiderSettings(PreferenceDataStoreFactory.create(scope = backgroundScope) { file })

        assertEquals(HrBand(120, 130), settings.enduranceHrBand.first())
        val lengths = settings.defaultLengths.first()
        assertEquals(60, lengths.minutesFor(WorkoutFamily.Endurance))
        assertEquals(45, lengths.minutesFor(WorkoutFamily.Intervals))
        assertEquals(45, lengths.minutesFor(WorkoutFamily.Hills))
        assertEquals(45, lengths.minutesFor(WorkoutFamily.Variance))
    }

    @Test
    fun `the HR band and default lengths are written to and read from DataStore`() = runTest {
        val settings = DataStoreRiderSettings(PreferenceDataStoreFactory.create(scope = backgroundScope) { file })

        settings.setEnduranceHrBand(HrBand(115, 125))
        settings.setDefaultLengths(DefaultLengths(enduranceMinutes = 50, otherMinutes = 40))

        assertEquals(HrBand(115, 125), settings.enduranceHrBand.first())
        assertEquals(DefaultLengths(enduranceMinutes = 50, otherMinutes = 40), settings.defaultLengths.first())
    }
}
