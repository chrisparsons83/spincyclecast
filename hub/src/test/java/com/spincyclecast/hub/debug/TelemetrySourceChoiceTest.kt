package com.spincyclecast.hub.debug

import kotlin.test.Test
import kotlin.test.assertEquals

class TelemetrySourceChoiceTest {

    @Test
    fun `every choice round-trips through its stored form`() {
        val choices = listOf(
            TelemetrySourceChoice.Real,
            TelemetrySourceChoice.Simulated,
            TelemetrySourceChoice.Replay(42),
        )
        for (choice in choices) {
            assertEquals(choice, choice.encode().decodeTelemetrySource())
        }
    }

    @Test
    fun `a missing or broken stored choice means the simulated Telemetry Source`() {
        assertEquals(TelemetrySourceChoice.Simulated, null.decodeTelemetrySource())
        assertEquals(TelemetrySourceChoice.Simulated, "".decodeTelemetrySource())
        assertEquals(TelemetrySourceChoice.Simulated, "something else".decodeTelemetrySource())
        assertEquals(TelemetrySourceChoice.Simulated, "replay:not-a-number".decodeTelemetrySource())
    }
}
