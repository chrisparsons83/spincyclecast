package com.spincyclecast.hub.telemetry

import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * Reads virtual time from a `runTest` scheduler, so `advanceTimeBy` moves a
 * simulated ride forward instantly and timestamps follow it.
 */
class TestClock(private val scheduler: TestCoroutineScheduler) : MonotonicClock {
    override fun now(): Duration = scheduler.currentTime.milliseconds
}
