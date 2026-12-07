package com.spincyclecast.hub.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.spincyclecast.hub.storage.WorkoutFamily
import com.spincyclecast.shared.OverlaySide
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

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
    fun `until changed, the Endurance HR band is 120 to 130 bpm rides default to 60 minutes for Endurance and 45 for the rest, and the overlay starts on the right`() = runTest {
        val settings = DataStoreRiderSettings(PreferenceDataStoreFactory.create(scope = backgroundScope) { file })

        assertEquals(HrBand(120, 130), settings.enduranceHrBand.first())
        val lengths = settings.defaultLengths.first()
        assertEquals(60, lengths.minutesFor(WorkoutFamily.Endurance))
        assertEquals(45, lengths.minutesFor(WorkoutFamily.Intervals))
        assertEquals(45, lengths.minutesFor(WorkoutFamily.Hills))
        assertEquals(45, lengths.minutesFor(WorkoutFamily.Variance))
        assertEquals(OverlaySide.Right, settings.lastOverlaySide.first())
    }

    @Test
    fun `the HR band, default lengths and last overlay side are written to and read from DataStore`() = runTest {
        val settings = DataStoreRiderSettings(PreferenceDataStoreFactory.create(scope = backgroundScope) { file })

        settings.setEnduranceHrBand(HrBand(115, 125))
        settings.setDefaultLengths(DefaultLengths(enduranceMinutes = 50, otherMinutes = 40))
        settings.setLastOverlaySide(OverlaySide.Top)

        assertEquals(HrBand(115, 125), settings.enduranceHrBand.first())
        assertEquals(DefaultLengths(enduranceMinutes = 50, otherMinutes = 40), settings.defaultLengths.first())
        assertEquals(OverlaySide.Top, settings.lastOverlaySide.first())
    }

    @Test
    fun `the bike is remembered across reads until forgotten`() = runTest {
        val settings = DataStoreRiderSettings(PreferenceDataStoreFactory.create(scope = backgroundScope) { file })
        assertNull(settings.rememberedBike.first(), "no bike is remembered before first use")

        settings.setRememberedBike(RememberedBike("C4:7F:51:00:12:34", "ICSE"))
        assertEquals(RememberedBike("C4:7F:51:00:12:34", "ICSE"), settings.rememberedBike.first())

        settings.setRememberedBike(null)
        assertNull(settings.rememberedBike.first(), "forgetting the bike clears it")
    }

    @Test
    fun `the HR Strap is remembered across reads until forgotten, apart from the bike`() = runTest {
        val settings = DataStoreRiderSettings(PreferenceDataStoreFactory.create(scope = backgroundScope) { file })
        settings.setRememberedBike(RememberedBike("C4:7F:51:00:12:34", "ICSE"))
        assertNull(settings.rememberedStrap.first(), "no strap is remembered before first use")

        settings.setRememberedStrap(RememberedStrap("E8:11:22:33:44:55", "R+2.0 2204"))
        assertEquals(RememberedStrap("E8:11:22:33:44:55", "R+2.0 2204"), settings.rememberedStrap.first())

        settings.setRememberedStrap(null)
        assertNull(settings.rememberedStrap.first(), "forgetting the strap clears it")
        assertEquals(RememberedBike("C4:7F:51:00:12:34", "ICSE"), settings.rememberedBike.first(), "the bike stays")
    }

    @Test
    fun `the one-time bike setup stays done once the rider has done it`() = runTest {
        val settings = DataStoreRiderSettings(PreferenceDataStoreFactory.create(scope = backgroundScope) { file })
        assertFalse(settings.bikeSetupDone.first(), "not done before first use")

        settings.setBikeSetupDone()

        assertTrue(settings.bikeSetupDone.first())
    }

    @Test
    fun `one Fallback Channel is kept across reads until cleared or replaced`() = runTest {
        val settings = DataStoreRiderSettings(PreferenceDataStoreFactory.create(scope = backgroundScope) { file })
        assertNull(settings.fallbackChannel.first(), "none is chosen before the rider chooses")

        settings.setFallbackChannel(FallbackChannel("UCbbc", "BBC News"))
        assertEquals(FallbackChannel("UCbbc", "BBC News"), settings.fallbackChannel.first())

        settings.setFallbackChannel(FallbackChannel("UCdw", "DW News"))
        assertEquals(FallbackChannel("UCdw", "DW News"), settings.fallbackChannel.first())

        settings.setFallbackChannel(null)
        assertNull(settings.fallbackChannel.first(), "clearing it leaves the queue to the rider's videos")
    }

    @Test
    fun `restoring a snapshot sets every setting and clears the ones it leaves empty`() = runTest {
        val settings = DataStoreRiderSettings(PreferenceDataStoreFactory.create(scope = backgroundScope) { file })
        settings.setRememberedBike(RememberedBike("AA:BB", "Bike"))
        settings.setFallbackChannel(FallbackChannel("UC1", "Channel"))

        val snapshot = RiderSettingsSnapshot(
            enduranceHrBand = HrBand(110, 118),
            defaultLengths = DefaultLengths(enduranceMinutes = 30, otherMinutes = 20),
            lastOverlaySide = OverlaySide.Top,
            rememberedStrap = RememberedStrap("CC:DD", "Strap"),
            bikeSetupDone = true,
        )
        settings.restore(snapshot)

        assertEquals(snapshot, settings.snapshot())
        assertNull(settings.rememberedBike.first())
        assertNull(settings.fallbackChannel.first())
    }
}
