package com.spincyclecast.hub.telemetry

import android.os.SystemClock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.nanoseconds

/**
 * A monotonic timeline for timestamping telemetry. Waiting is done with
 * coroutine `delay`, so a test that runs on a virtual-time dispatcher and reads
 * its time from the same scheduler (see `TestClock` in the tests) advances
 * simulated time without waiting in real time.
 */
fun interface MonotonicClock {
    fun now(): Duration
}

/** Time since boot, including deep sleep. */
object SystemMonotonicClock : MonotonicClock {
    override fun now(): Duration = SystemClock.elapsedRealtimeNanos().nanoseconds
}
