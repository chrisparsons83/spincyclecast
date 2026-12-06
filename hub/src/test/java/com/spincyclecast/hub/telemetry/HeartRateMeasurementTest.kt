package com.spincyclecast.hub.telemetry

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * The Heart Rate Measurement (`0x2A37`) parser, against frames built by the
 * Heart Rate Profile's flags: the value's width, sensor contact, and the
 * optional fields after it that the Ride Hub ignores.
 */
class HeartRateMeasurementTest {

    @Test
    fun `an 8-bit value is the heart rate in bpm`() {
        assertEquals(128, parseHeartRateMeasurement(bytes(0x00, 128)))
    }

    @Test
    fun `a 16-bit value is read little-endian`() {
        assertEquals(300, parseHeartRateMeasurement(bytes(0x01, 0x2c, 0x01)))
    }

    @Test
    fun `energy expended and RR intervals after the value are ignored`() {
        // Flags: energy expended (bit 3) and RR interval (bit 4) present.
        assertEquals(121, parseHeartRateMeasurement(bytes(0x18, 121, 0x10, 0x00, 0x20, 0x03, 0x21, 0x03)))
    }

    @Test
    fun `a strap that has lost skin contact gives no heart rate`() {
        // Contact supported (bit 2) but not detected (bit 1 clear): the value is not a heartbeat.
        assertNull(parseHeartRateMeasurement(bytes(0x04, 0)))
        assertEquals(125, parseHeartRateMeasurement(bytes(0x06, 125)), "supported and detected is a reading")
        assertEquals(125, parseHeartRateMeasurement(bytes(0x02, 125)), "contact not supported is read as it is")
    }

    @Test
    fun `a value of zero is not a heartbeat even when contact is not reported`() {
        assertNull(parseHeartRateMeasurement(bytes(0x00, 0)))
        assertNull(parseHeartRateMeasurement(bytes(0x01, 0, 0)))
    }

    @Test
    fun `a frame too short for its value is not a reading`() {
        assertNull(parseHeartRateMeasurement(bytes()))
        assertNull(parseHeartRateMeasurement(bytes(0x00)))
        assertNull(parseHeartRateMeasurement(bytes(0x01, 0x80)))
    }

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }
}
