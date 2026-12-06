package com.spincyclecast.hub.telemetry

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * The FTMS Indoor Bike Data parser against captured packets. The 26-byte
 * `0x09FE` frame is one the IC Bike SE sent (research/bowflex-ble); the
 * capture holds no other frame shapes, so the rest are that frame with
 * fields edited, or built by the FTMS flags.
 */
class IndoorBikeDataTest {

    @Test
    fun `the bike's 26-byte 0x09FE frame gives power, cadence and resistance`() {
        // Captured on an IC Bike SE: 13.27 km/h, 66 rpm, 441 m, resistance 12, 20 W, 153 s.
        val frame = hex("fe09 2f05 0b04 8400 6d00 b90100 0c00 1400 0f00 0200 5500 01 9900")

        assertEquals(IndoorBikeData(watts = 20, cadenceRpm = 66.0, resistance = 12), parseIndoorBikeData(frame))
    }

    @Test
    fun `cadence keeps its half-rpm resolution`() {
        // 85.5 rpm, resistance 47, 183 W; average cadence 54.5 rpm and average power 15 W are ignored.
        val frame = hex("fe09 2f05 0b04 ab00 6d00 b90100 2f00 b700 0f00 0200 5500 01 9900")

        assertEquals(IndoorBikeData(watts = 183, cadenceRpm = 85.5, resistance = 47), parseIndoorBikeData(frame))
    }

    @Test
    fun `the flags decide which fields are present`() {
        // Flags 0x0045: no speed (bit 0 set), cadence 90 rpm and 150 W only.
        val frame = hex("4500 b400 9600")

        assertEquals(IndoorBikeData(watts = 150, cadenceRpm = 90.0, resistance = null), parseIndoorBikeData(frame))
    }

    @Test
    fun `heart rate and the time fields after power are skipped`() {
        // Flags 0x1F64: speed, cadence 70 rpm, resistance 30, 120 W, energy, HR 140, MET, elapsed and remaining time.
        val frame = hex("641f 2f05 8c00 1e00 7800 0200 5500 01 8c 0a 9900 1000")

        assertEquals(IndoorBikeData(watts = 120, cadenceRpm = 70.0, resistance = 30), parseIndoorBikeData(frame))
    }

    @Test
    fun `power is signed`() {
        val frame = hex("4100 fbff")

        assertEquals(-5, parseIndoorBikeData(frame)?.watts)
    }

    @Test
    fun `a frame cut short keeps the fields that arrived whole`() {
        // The 26-byte frame cut to 20 bytes, as a default 23-byte MTU would deliver it.
        val frame = hex("fe09 2f05 0b04 8400 6d00 b90100 0c00 1400 0f00 02")

        assertEquals(IndoorBikeData(watts = 20, cadenceRpm = 66.0, resistance = 12), parseIndoorBikeData(frame))
    }

    @Test
    fun `a frame cut inside a field leaves that field and the rest empty`() {
        val frame = hex("fe09 2f05 0b04 8400 6d00 b90100 0c00 14")

        assertEquals(IndoorBikeData(watts = null, cadenceRpm = 66.0, resistance = 12), parseIndoorBikeData(frame))
    }

    @Test
    fun `a frame without its flags is not a reading`() {
        assertNull(parseIndoorBikeData(hex("fe")))
    }

    private fun hex(text: String): ByteArray =
        text.replace(" ", "").chunked(2).map { it.toInt(16).toByte() }.toByteArray()
}
