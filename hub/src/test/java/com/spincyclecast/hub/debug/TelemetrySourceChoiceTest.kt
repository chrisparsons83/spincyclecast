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
    fun `a missing or broken stored choice means the real bike and HR Strap`() {
        assertEquals(TelemetrySourceChoice.Real, null.decodeTelemetrySource())
        assertEquals(TelemetrySourceChoice.Real, "".decodeTelemetrySource())
        assertEquals(TelemetrySourceChoice.Real, "something else".decodeTelemetrySource())
        assertEquals(TelemetrySourceChoice.Real, "replay:not-a-number".decodeTelemetrySource())
    }
}
