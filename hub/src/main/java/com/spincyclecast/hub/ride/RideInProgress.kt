package com.spincyclecast.hub.ride

import com.spincyclecast.hub.queue.QueuedVideo
import com.spincyclecast.hub.settings.HrBand
import com.spincyclecast.hub.storage.Pause
import com.spincyclecast.hub.storage.Ride
import com.spincyclecast.hub.storage.RideDao
import com.spincyclecast.hub.storage.RideMode
import com.spincyclecast.hub.storage.RideStatus
import com.spincyclecast.hub.storage.Sample
import com.spincyclecast.hub.storage.WorkoutFamily
import com.spincyclecast.hub.storage.workoutSteps
import com.spincyclecast.hub.telemetry.MonotonicClock
import com.spincyclecast.hub.telemetry.TelemetrySource
import com.spincyclecast.hub.workout.WorkoutStep
import com.spincyclecast.hub.workout.generateWorkout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.Instant

/**
 * A ride in progress: its Ride row is written when it starts, a Sample every
 * second while it runs, a Pause whenever the ride clock stops (the rider's own
 * pause, or the bike's Signal Lost auto-pause), and its summary when it ends.
 * A Workout's steps are generated and frozen on the ride as it starts, and it
 * stops recording at its Planned Length.
 */
class RideInProgress private constructor(
    val rideId: Long,
    /** The live numbers, elapsed time, paused state and signals, for the Ride Screen. */
    val recorder: RideRecorder,
    /** The Workout's frozen steps; none for a Free Ride. */
    val steps: List<WorkoutStep>,
    /** The Workout's Planned Length; null for a Free Ride, which has none. */
    val plannedLengthSeconds: Int?,
    /** The Steady Watts the steps were scaled from, nudge included; null for a Free Ride. */
    val nudgedSteadyWatts: Int?,
    /** The Endurance HR band an Endurance ride is ridden to; null for any other ride. */
    val enduranceHrBand: HrBand?,
    /** The Cue engine for a Workout; null for a Free Ride, which has no targets. */
    private val cueEngine: CueEngine?,
    initialSamples: List<Sample>,
    private val rides: RideDao,
    private val wallClock: Clock,
    scope: CoroutineScope,
) {
    /** The Samples recorded so far, so the live cue can smooth HR and count time in band. */
    private val recorded = initialSamples.toMutableList()

    private val _cue = MutableStateFlow(cueEngine?.cue(recorded, recorder.live.value, recorder.secondsRidden.value))

    /** The current step's readout and cue: the phone's fallback when the TV isn't there. */
    val cue: StateFlow<StepCue?> = _cue.asStateFlow()

    private val _soFar = MutableStateFlow(rideSoFar(recorded))

    /** The ride's recent and average watts and its kcal, from the Samples recorded so far. */
    val soFar: StateFlow<RideSoFar> = _soFar.asStateFlow()

    private var openPause: Pause? = null

    /** Which of [steps] is ridden at [second]; null for a Free Ride or once the steps are done. */
    fun stepIndexAt(second: Int): Int? = steps.indexOfFirst { second >= it.startSecond && second < it.endSecond }.takeIf { it >= 0 }

    /** Keeps the rider's pause and the bike auto-pause from both opening a Pause at once. */
    private val pausing = Mutex()

    private val recording: Job = scope.launch {
        // A matched step's Cadence Band follows the knob at once, though no Sample is written while paused.
        val knobTurns = launch {
            recorder.live.map { it.resistance }.distinctUntilChanged().collect {
                if (_cue.value?.matched == true) updateCue(recorder.secondsRidden.value)
            }
        }
        recorder.record(
            rideId = rideId,
            onAutoPause = { pausing.withLock { storePause() } },
            onAutoResume = { pausing.withLock { closeOpenPause() } },
            write = { sample ->
                rides.insert(sample)
                recorded += sample
                _soFar.value = rideSoFar(recorded)
                updateCue(sample.secondOffset + 1)
            },
        )
        knobTurns.cancel()
    }

    private fun updateCue(secondsRidden: Int) {
        _cue.value = cueEngine?.cue(recorded, recorder.live.value, secondsRidden)
    }

    /**
     * Stores the start of a pause, then stops the ride clock; the pause is
     * stored first so a failed write leaves the ride running, not paused with
     * no Pause to resume.
     */
    suspend fun pause() = pausing.withLock {
        if (storePause()) recorder.pause()
    }

    /** Closes the pause and restarts the ride clock. */
    suspend fun resume() = pausing.withLock {
        if (closeOpenPause()) recorder.resume()
    }

    /**
     * Suspends until recording stops; true when it stopped because the Planned
     * Length had been ridden, so the ride is due to end.
     */
    suspend fun awaitPlannedLength(): Boolean {
        recording.join()
        return !recording.isCancelled
    }

    /**
     * Stops recording and closes any open pause, then works out the summary
     * from the stored Samples and saves it on the ride.
     */
    suspend fun end(): RideSummary {
        recording.cancelAndJoin()
        // Read back rather than from [openPause]: recording can stop with an auto-pause stored but not yet held.
        rides.closeStoredPause(rideId) { wallClock.instant() }
        return saveSummary(checkNotNull(rides.ride(rideId)) { "ride $rideId is missing" }, rides)
    }

    /** Stores a Pause row for the start of the clock stopping; false when a pause is already open. */
    private suspend fun storePause(): Boolean {
        if (openPause != null) return false
        val pause = Pause(rideId = rideId, startedAt = wallClock.instant())
        openPause = pause.copy(id = rides.insert(pause))
        return true
    }

    /** Stores the end of the open pause as now; false when the ride isn't paused. */
    private suspend fun closeOpenPause(): Boolean {
        val pause = openPause ?: return false
        rides.update(pause.copy(endedAt = wallClock.instant()))
        openPause = null
        return true
    }

    companion object {
        /** Starts recording a Free Ride from [source] in [scope], saving the Ride Queue it starts with. */
        suspend fun startFreeRide(
            source: TelemetrySource,
            clock: MonotonicClock,
            wallClock: Clock,
            rides: RideDao,
            scope: CoroutineScope,
            alerter: RideAlerter = NoRideAlerter,
            queue: List<QueuedVideo> = emptyList(),
        ): RideInProgress {
            val rideId = rides.insertRide(
                Ride(startedAt = wallClock.instant(), timeZone = wallClock.zone.id, mode = RideMode.FreeRide),
                steps = emptyList(),
                queue = queue,
            )
            val recorder = RideRecorder(source, clock, alerter)
            return RideInProgress(
                rideId = rideId,
                recorder = recorder,
                steps = emptyList(),
                plannedLengthSeconds = null,
                nudgedSteadyWatts = null,
                enduranceHrBand = null,
                cueEngine = null,
                initialSamples = emptyList(),
                rides = rides,
                wallClock = wallClock,
                scope = scope,
            )
        }

        /**
         * Starts recording [plan] from [source] in [scope]: generates its steps
         * from [steadyWatts] and the plan's nudge, and saves them on the ride
         * with the plan, the Steady Watts and [hrBand] in force, and the Ride
         * Queue it starts with.
         */
        suspend fun startWorkout(
            plan: RidePlan.Workout,
            steadyWatts: Int,
            hrBand: HrBand,
            source: TelemetrySource,
            clock: MonotonicClock,
            wallClock: Clock,
            rides: RideDao,
            scope: CoroutineScope,
            alerter: RideAlerter = NoRideAlerter,
            knobHints: KnobHintTable = KnobHintTable.Empty,
            cadenceCurves: CadenceCurves = CadenceCurves.Empty,
            queue: List<QueuedVideo> = emptyList(),
        ): RideInProgress {
            val steps = generateWorkout(plan.family, plan.shape, plan.lengthMinutes, steadyWatts, plan.nudgeWatts)
            val plannedLengthSeconds = plan.lengthMinutes * 60
            val rideId = rides.insertRide(
                Ride(
                    startedAt = wallClock.instant(),
                    timeZone = wallClock.zone.id,
                    mode = RideMode.Workout,
                    plannedLengthSeconds = plannedLengthSeconds,
                    workoutFamily = plan.family,
                    workoutShape = plan.shape,
                    steadyWatts = steadyWatts,
                    nudgeWatts = plan.nudgeWatts,
                    hrBandLowBpm = hrBand.lowBpm,
                    hrBandHighBpm = hrBand.highBpm,
                ),
                steps,
                queue,
            )
            val recorder = RideRecorder(source, clock, alerter, plannedLengthSeconds = plannedLengthSeconds)
            return RideInProgress(
                rideId = rideId,
                recorder = recorder,
                steps = steps,
                plannedLengthSeconds = plannedLengthSeconds,
                nudgedSteadyWatts = steadyWatts + plan.nudgeWatts,
                enduranceHrBand = hrBand.takeIf { plan.family == WorkoutFamily.Endurance },
                cueEngine = CueEngine(steps, plan.family, hrBand, knobHints, cadenceCurves),
                initialSamples = emptyList(),
                rides = rides,
                wallClock = wallClock,
                scope = scope,
            )
        }

        /**
         * Picks up a ride the app died during. The time since it last recorded
         * becomes a Pause, so the ride clock ignores it and no Samples are
         * invented for it; recording then carries on at the next second offset.
         * A ride that died while paused just has its open pause closed.
         */
        suspend fun resume(
            rideId: Long,
            source: TelemetrySource,
            clock: MonotonicClock,
            wallClock: Clock,
            rides: RideDao,
            scope: CoroutineScope,
            alerter: RideAlerter = NoRideAlerter,
            knobHints: KnobHintTable = KnobHintTable.Empty,
            cadenceCurves: CadenceCurves = CadenceCurves.Empty,
        ): RideInProgress {
            val ride = checkNotNull(rides.ride(rideId)) { "ride $rideId is missing" }
            val secondsRidden = rides.sampleCount(rideId)
            val samples = rides.samples(rideId)
            val pauses = rides.pauses(rideId)
            if (!rides.closeStoredPause(rideId) { wallClock.instant() }) {
                val stoppedAt = stoppedAt(ride, secondsRidden, pauses)
                val now = wallClock.instant()
                if (now > stoppedAt) rides.insert(Pause(rideId = rideId, startedAt = stoppedAt, endedAt = now))
            }
            val recorder = RideRecorder(source, clock, alerter, secondsRidden, ride.plannedLengthSeconds)
            val steps = rides.workoutSteps(rideId)
            val band = HrBand(ride.hrBandLowBpm ?: HrBand.Default.lowBpm, ride.hrBandHighBpm ?: HrBand.Default.highBpm)
            val cueEngine = if (steps.isEmpty()) null else CueEngine(steps, ride.workoutFamily, band, knobHints, cadenceCurves)
            return RideInProgress(
                rideId = rideId,
                recorder = recorder,
                steps = steps,
                plannedLengthSeconds = ride.plannedLengthSeconds,
                nudgedSteadyWatts = ride.steadyWatts?.let { it + (ride.nudgeWatts ?: 0) },
                enduranceHrBand = band.takeIf { ride.workoutFamily == WorkoutFamily.Endurance },
                cueEngine = cueEngine,
                initialSamples = samples,
                rides = rides,
                wallClock = wallClock,
                scope = scope,
            )
        }

        /**
         * Ends a ride the app died during, without picking it back up: the
         * ride ends where it stopped, so a pause still open when the app died
         * is closed where it began rather than running until now. Returns the
         * summary saved on the ride.
         */
        suspend fun endInterrupted(ride: Ride, rides: RideDao): RideSummary {
            rides.closeStoredPause(ride.id) { open -> open.startedAt }
            return saveSummary(ride, rides)
        }

        /** Works out [ride]'s summary from its stored Samples and steps and saves it, completing the ride. */
        private suspend fun saveSummary(ride: Ride, rides: RideDao): RideSummary {
            val summary = summarise(ride, rides)
            rides.update(
                ride.copy(status = RideStatus.Complete, actualLengthSeconds = summary.secondsRidden, summary = summary),
            )
            return summary
        }
    }
}

/** Ends the Pause left open on the stored ride [rideId] at [endedAt]; false when none is open. */
private suspend fun RideDao.closeStoredPause(rideId: Long, endedAt: (Pause) -> Instant): Boolean {
    val open = pauses(rideId).openPause() ?: return false
    update(open.copy(endedAt = endedAt(open)))
    return true
}
