package com.spincyclecast.hub.telemetry

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestCoroutineScheduler
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

/**
 * A wall clock that starts at a fixed instant and follows a `runTest`
 * scheduler, so pauses stored while a simulated ride runs have times that move
 * with virtual time.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TestWallClock(
    private val scheduler: TestCoroutineScheduler,
    private val start: Instant = Instant.parse("2026-12-03T18:40:00Z"),
    private val zone: ZoneId = ZoneId.of("America/Los_Angeles"),
) : Clock() {
    override fun instant(): Instant = start.plusMillis(scheduler.currentTime)

    override fun getZone(): ZoneId = zone

    override fun withZone(zone: ZoneId): Clock = TestWallClock(scheduler, start, zone)
}
