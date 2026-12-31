package com.spincyclecast.hub

import com.spincyclecast.hub.history.History
import com.spincyclecast.hub.history.RideDetail
import com.spincyclecast.hub.history.RideTraces
import com.spincyclecast.hub.history.history
import com.spincyclecast.hub.history.rideDetail
import com.spincyclecast.hub.history.rideTraces
import com.spincyclecast.hub.queue.QueuedVideo
import com.spincyclecast.hub.queue.RidePlaylist
import com.spincyclecast.hub.queue.RidePlaylists
import com.spincyclecast.hub.queue.WatchProgressTracker
import com.spincyclecast.hub.ride.CadenceCurves
import com.spincyclecast.hub.ride.KnobHintTable
import com.spincyclecast.hub.ride.NoRideAlerter
import com.spincyclecast.hub.ride.ResumableRide
import com.spincyclecast.hub.ride.RideAlerter
import com.spincyclecast.hub.ride.RideInProgress
import com.spincyclecast.hub.ride.RidePlan
import com.spincyclecast.hub.ride.RideSummary
import com.spincyclecast.hub.ride.reachedPlannedLength
import com.spincyclecast.hub.ride.resumableRide
import com.spincyclecast.hub.settings.HrBand
import com.spincyclecast.hub.storage.Ride
import com.spincyclecast.hub.storage.RideDao
import com.spincyclecast.hub.storage.RideStatus
import com.spincyclecast.hub.storage.SteadyWattsChange
import com.spincyclecast.hub.storage.SteadyWattsChangeReason
import com.spincyclecast.hub.storage.WatchProgressDao
import com.spincyclecast.hub.storage.WorkoutFamily
import com.spincyclecast.hub.storage.nudgedSteadyWatts
import com.spincyclecast.hub.storage.queuedVideos
import com.spincyclecast.hub.storage.workoutSteps
import com.spincyclecast.hub.telemetry.MonotonicClock
import com.spincyclecast.hub.telemetry.TelemetrySource
import com.spincyclecast.hub.workout.NotEvidence
import com.spincyclecast.hub.workout.ShapeRotation
import com.spincyclecast.hub.workout.SteadyWattsAdvice
import com.spincyclecast.hub.workout.SteadyWattsOffer
import com.spincyclecast.hub.workout.SteadyWattsOfferAnswer
import com.spincyclecast.hub.workout.WeeklyPlan
import com.spincyclecast.hub.workout.WorkoutShape
import com.spincyclecast.hub.workout.WorkoutStep
import com.spincyclecast.hub.workout.adviseSteadyWatts
import com.spincyclecast.hub.workout.weeklyPlan
import com.spincyclecast.shared.TvMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.LocalDate

/** Where the Ride Hub is: before a ride, offering an interrupted one, riding, or looking at the summary of the ride just ended. */
sealed interface RideHubState {
    data object Start : RideHubState

    /** A ride was cut short by the app dying; the rider decides what happens to it. */
    data class ResumeOffer(val ride: ResumableRide) : RideHubState

    data class Riding(
        val ride: RideInProgress,
        /** Where writing the ride's Ride Queue to YouTube has got to, for the TV and the Ride Screen. */
        val playlist: StateFlow<RidePlaylist> = NO_PLAYLIST,
    ) : RideHubState

    data class Ended(
        val rideId: Long,
        val summary: RideSummary,
        /** A false start is offered for discard; a ride the rider chose to save is not. */
        val offersDiscard: Boolean = summary.secondsRidden < SHORT_RIDE_SECONDS,
        /** Null for a Free Ride. */
        val workoutFamily: WorkoutFamily? = null,
        /** Null for a Free Ride and for Endurance. */
        val workoutShape: WorkoutShape? = null,
        /** The Workout's frozen steps, for the profile behind the watts line and the time in band list; none for a Free Ride. */
        val steps: List<WorkoutStep> = emptyList(),
        /** The Steady Watts the steps were scaled from, nudge included; null for a Free Ride. */
        val nudgedSteadyWatts: Int? = null,
        /** The change to Steady Watts offered after this ride, with the rider's answer once given. */
        val steadyWattsOffer: SteadyWattsOffer? = null,
        /** Why this ride can't change Steady Watts, for the summary to say quietly; null when it can. */
        val notEvidence: NotEvidence? = null,
        /** The ride second by second, for its watts and HR charts. */
        val traces: RideTraces = RideTraces(),
    ) : RideHubState
}

/** The playlist of a ride with no Ride Queue. */
private val NO_PLAYLIST: StateFlow<RidePlaylist> = MutableStateFlow(RidePlaylist.NoQueue())

/** A ride shorter than this is offered for discard when it ends. */
private const val SHORT_RIDE_SECONDS = 5 * 60

/** How many recent Samples the knob hint table learns from: a few rides' worth. */
private const val KNOB_HINT_SAMPLE_LIMIT = 10_000

/** How many recent Samples of each kind of ride the cadence curves learn from: a few rides' worth of each. */
private const val CADENCE_CURVE_SAMPLE_LIMIT = 10_000

/**
 * Runs one ride at a time for the whole app, so the ride outlives the screens.
 * The ride service starts the ride and keeps it recording; ending it saves the
 * summary in [scope], so leaving the app mid-save loses nothing. A Workout ends
 * itself the same way once its Planned Length has been ridden. A ride left
 * Incomplete when the app launches was cut short by the app dying, so it is
 * kept and offered back rather than thrown away; one already ridden to its
 * Planned Length is saved and its summary shown.
 */
class RideHub(
    private val newTelemetrySource: () -> TelemetrySource,
    private val clock: MonotonicClock,
    private val wallClock: Clock,
    private val rides: RideDao,
    private val scope: CoroutineScope,
    private val alerter: RideAlerter = NoRideAlerter,
    /** The rider's current Steady Watts; null until first entered, and a Workout needs it. */
    private val steadyWatts: suspend () -> Int? = { null },
    /** Logs a change to Steady Watts, as accepting an offer does. */
    private val changeSteadyWatts: suspend (watts: Int, reason: SteadyWattsChangeReason) -> Unit = { _, _ -> },
    /** The Endurance HR band in force, saved on each Workout ride. */
    private val hrBand: suspend () -> HrBand = { HrBand.Default },
    /** The Steady Watts change log, for History's fitness chart. */
    private val steadyWattsChanges: suspend () -> List<SteadyWattsChange> = { emptyList() },
    /** Writes each ride's Ride Queue to YouTube as the ride starts; null leaves YouTube alone. */
    private val ridePlaylists: RidePlaylists? = null,
    /** Where Watch Progress is kept, in the same database as the rides; null keeps none. */
    watchProgress: WatchProgressDao? = null,
) {
    private val watchProgressTracker = watchProgress?.let { WatchProgressTracker(it, wallClock) }

    private val _state = MutableStateFlow<RideHubState>(RideHubState.Start)
    val state: StateFlow<RideHubState> = _state.asStateFlow()

    private val changing = Mutex()

    /** The Ride Queue's writing for the latest ride started with one, to write again if it fails. */
    private var playlistWriting: MutableStateFlow<RidePlaylist>? = null

    init {
        // A ride's row is written when it starts, so one still Incomplete when
        // the app launches was cut short by the app dying: offer it back.
        scope.launch { changing.withLock { offerInterruptedRide() } }
    }

    /**
     * Starts [plan] recording in [recordingScope] with the Ride Queue
     * [queue], unless a ride is already under way or the Telemetry Source
     * isn't ready (the real bike not connected). A Workout is scaled from
     * the current Steady Watts, so it cannot start until the rider has
     * entered one. A ride with a queue writes it to YouTube alongside the
     * recording, so the ride never waits for YouTube.
     */
    suspend fun startRide(
        plan: RidePlan,
        recordingScope: CoroutineScope,
        queue: List<QueuedVideo> = emptyList(),
    ) = changing.withLock {
        if (_state.value != RideHubState.Start) return@withLock
        if (offerInterruptedRide()) return@withLock
        val source = newTelemetrySource()
        if (!source.readyToStart()) return@withLock
        val ride = when (plan) {
            RidePlan.FreeRide ->
                RideInProgress.startFreeRide(
                    source, clock, wallClock, rides, recordingScope, alerter, queue,
                )
            is RidePlan.Workout -> {
                val watts = steadyWatts() ?: return@withLock
                RideInProgress.startWorkout(
                    plan, watts, hrBand(), source, clock, wallClock, rides, recordingScope, alerter,
                    knobHints(), cadenceCurves(), queue,
                )
            }
        }
        _state.value = RideHubState.Riding(ride, writePlaylist(ride.rideId, queue))
        endAtPlannedLength(ride)
    }

    /**
     * Starts writing [queue] to YouTube for the ride [rideId]. It runs in the
     * Ride Hub's [scope], not the ride's recording scope, so a ride ended
     * mid-write doesn't leave a playlist half-made and unrecorded.
     */
    private suspend fun writePlaylist(rideId: Long, queue: List<QueuedVideo>): StateFlow<RidePlaylist> {
        val writer = ridePlaylists
        if (queue.isEmpty() || writer == null) return NO_PLAYLIST
        val ride = rides.ride(rideId) ?: return NO_PLAYLIST
        val playlist = MutableStateFlow<RidePlaylist>(RidePlaylist.Writing())
        playlistWriting = playlist
        scope.launch { writer.write(ride, queue, rides, playlist) }
        return playlist
    }

    /**
     * Writes the Ride Queue of the ride under way to YouTube again, as the
     * first write did; a no-op unless its writing has failed, so there is only
     * ever one write at a time.
     */
    fun retryPlaylist() = locked {
        val riding = _state.value as? RideHubState.Riding ?: return@locked
        val playlist = playlistWriting?.takeIf { it === riding.playlist } ?: return@locked
        val failed = playlist.value as? RidePlaylist.Failed ?: return@locked
        val writer = ridePlaylists ?: return@locked
        val ride = rides.ride(riding.ride.rideId) ?: return@locked
        val queue = rides.queuedVideos(ride.id)
        playlist.value = RidePlaylist.Writing(failed.dropped)
        scope.launch { writer.write(ride, queue, rides, playlist, again = true) }
    }

    /**
     * Picks up an interrupted ride in [recordingScope]; a no-op unless the
     * ride is still Incomplete and nothing else is under way.
     */
    suspend fun resumeRide(rideId: Long, recordingScope: CoroutineScope) = changing.withLock {
        if (_state.value is RideHubState.Riding) return@withLock
        incompleteRide(rideId) ?: return@withLock
        val resumed = RideInProgress.resume(
            rideId, newTelemetrySource(), clock, wallClock, rides, recordingScope, alerter, knobHints(), cadenceCurves(),
        )
        // The TV is likely still playing the playlist written when the ride began.
        val playlist = rides.ride(rideId)?.playlistId?.let { MutableStateFlow(RidePlaylist.Ready(it)) } ?: NO_PLAYLIST
        _state.value = RideHubState.Riding(resumed, playlist)
        endAtPlannedLength(resumed)
    }

    /** Where each Workout Family's shape rotation stands, from the Workouts saved in history. */
    suspend fun shapeRotation(): ShapeRotation = ShapeRotation(
        WorkoutFamily.entries.mapNotNull { family -> rides.lastShape(family)?.let { family to it } }.toMap(),
    )

    /** The rider's week against the Weekly Plan, from the finished rides in history. */
    suspend fun weeklyPlan(): WeeklyPlan =
        weeklyPlan(rides.ridesWithStatus(RideStatus.Complete), LocalDate.now(wallClock))

    /** The History page, worked out from the finished rides and the Steady Watts log. */
    suspend fun history(): History = changing.withLock {
        history(
            rides.ridesWithStatus(RideStatus.Complete),
            steadyWattsChanges(),
            LocalDate.now(wallClock),
            wallClock.zone,
        )
    }

    /**
     * A finished ride as History opens it for the ride detail screen, with
     * its Samples, steps, Ride Queue and any answered offer; null when there is
     * no such finished ride. An offer left unanswered is not shown, as it can
     * no longer be answered. The Ride Hub stays at the start.
     */
    suspend fun rideDetail(rideId: Long): RideDetail? = changing.withLock {
        val ride = rides.ride(rideId)?.takeIf { it.status == RideStatus.Complete } ?: return@withLock null
        val summary = ride.summary ?: return@withLock null
        rideDetail(
            ride, summary, rides.samples(rideId), rides.workoutSteps(rideId), rides.queuedVideos(rideId),
            rides.ridesWithStatus(RideStatus.Complete),
        )
    }

    /** Deletes a finished ride opened from History, along with its Samples, pauses and YouTube playlist, before returning. */
    suspend fun deleteSavedRide(rideId: Long) = changing.withLock { deleteWithPlaylist(rideId) }

    /**
     * Keeps Watch Progress for the video of the ride's Ride Queue that the TV
     * says is playing; a no-op unless a ride is under way.
     */
    suspend fun recordNowPlaying(nowPlaying: TvMessage.NowPlaying) {
        val tracker = watchProgressTracker ?: return
        val riding = _state.value as? RideHubState.Riding ?: return
        // Read afresh: videos gone from YouTube are dropped from the stored queue as the playlist is written.
        tracker.record(rides.queuedVideos(riding.ride.rideId), nowPlaying)
    }

    /** Stops the ride clock and the Samples; a no-op unless a ride is under way. */
    fun pause() = withRide { it.pause() }

    /** Restarts the ride clock where it stopped; a no-op unless a ride is under way. */
    fun resume() = withRide { it.resume() }

    fun endRide() = withRide { ride ->
        _state.value = endedState(ride.rideId, ride.end())
    }

    /**
     * Ends [ride] as [endRide] does once its Planned Length has been ridden,
     * and alerts the rider. It waits in [scope], not the ride's recording
     * scope, which the ride service cancels as soon as the ride has ended.
     */
    private fun endAtPlannedLength(ride: RideInProgress) {
        scope.launch {
            if (!ride.awaitPlannedLength()) return@launch
            changing.withLock {
                // The rider may have pressed End ride at the same moment.
                if ((_state.value as? RideHubState.Riding)?.ride !== ride) return@withLock
                val summary = ride.end()
                // Alerted before the state moves on, while the ride service is still in the foreground.
                runCatching { alerter.plannedLengthReached() }
                _state.value = endedState(ride.rideId, summary)
            }
        }
    }

    /**
     * Finalises an interrupted ride with its summary, as the ride's End & save
     * choice. The rider chose to keep it, so it is not offered for discard.
     */
    fun endIncompleteRide(rideId: Long) = locked {
        val ride = incompleteRide(rideId) ?: return@locked
        saveInterruptedRide(ride)
    }

    /** Deletes a ride along with its Samples, pauses and YouTube playlist, returning to the start if it was the ride shown. */
    fun deleteRide(rideId: Long) = locked {
        deleteWithPlaylist(rideId)
        when (val state = _state.value) {
            is RideHubState.Ended -> if (state.rideId == rideId) _state.value = RideHubState.Start
            is RideHubState.ResumeOffer -> if (state.ride.rideId == rideId) _state.value = RideHubState.Start
            else -> Unit
        }
    }

    /**
     * Saves the rider's [answer] to the offer on the summary showing, and on
     * Accept logs the change to Steady Watts; a no-op once answered.
     */
    fun answerSteadyWattsOffer(answer: SteadyWattsOfferAnswer) = locked {
        val ended = _state.value as? RideHubState.Ended ?: return@locked
        val offer = ended.steadyWattsOffer?.takeIf { it.answer == null } ?: return@locked
        val ride = rides.ride(ended.rideId) ?: return@locked
        val answered = offer.copy(answer = answer)
        rides.update(ride.copy(steadyWattsOffer = answered))
        if (answer == SteadyWattsOfferAnswer.Accepted) changeSteadyWatts(offer.toWatts, offer.reason.changeReason)
        _state.value = ended.copy(steadyWattsOffer = answered)
    }

    /** Back to the start, ready for the next ride. */
    fun done() {
        _state.value.let { if (it is RideHubState.Ended) _state.compareAndSet(it, RideHubState.Start) }
    }

    /**
     * Offers an unfinished ride back, if there is one and nothing is under way,
     * or saves it and shows its summary if it was ridden to its Planned Length;
     * true when either is now on screen.
     */
    private suspend fun offerInterruptedRide(): Boolean {
        if (_state.value != RideHubState.Start) return false
        val ride = rides.ridesWithStatus(RideStatus.Incomplete).firstOrNull() ?: return false
        val secondsRidden = rides.sampleCount(ride.id)
        if (reachedPlannedLength(secondsRidden, ride.plannedLengthSeconds)) {
            saveInterruptedRide(ride)
        } else {
            _state.value = RideHubState.ResumeOffer(resumableRide(ride, secondsRidden, rides.pauses(ride.id)))
        }
        return true
    }

    /** Saves a ride the app died during where it stopped, and shows its summary, not offering it for discard. */
    private suspend fun saveInterruptedRide(ride: Ride) {
        _state.value = endedState(ride.id, RideInProgress.endInterrupted(ride, rides)).copy(offersDiscard = false)
    }

    /**
     * The summary screen's view of the ride [rideId], which has just been
     * summarised, with the advisor's offer saved on the ride.
     */
    private suspend fun endedState(rideId: Long, summary: RideSummary): RideHubState.Ended {
        val ride = rides.ride(rideId) ?: return RideHubState.Ended(rideId, summary)
        val advice = advise(ride)
        return summaryState(ride, summary, advice.offer, advice.notEvidence)
    }

    /** The summary screen's view of [ride] with [summary]. */
    private suspend fun summaryState(
        ride: Ride,
        summary: RideSummary,
        offer: SteadyWattsOffer?,
        notEvidence: NotEvidence?,
    ) = RideHubState.Ended(
        rideId = ride.id,
        summary = summary,
        workoutFamily = ride.workoutFamily,
        workoutShape = ride.workoutShape,
        steps = rides.workoutSteps(ride.id),
        nudgedSteadyWatts = ride.nudgedSteadyWatts(),
        steadyWattsOffer = offer,
        notEvidence = notEvidence,
        traces = rideTraces(ride, rides.samples(ride.id)),
    )

    /** Asks the advisor about [ride], just finished, and saves any offer on the ride. */
    private suspend fun advise(ride: Ride): SteadyWattsAdvice {
        val advice = adviseSteadyWatts(ride, rides.ridesWithStatus(RideStatus.Complete), steadyWatts())
        if (advice.offer != null) rides.update(ride.copy(steadyWattsOffer = advice.offer))
        return advice
    }

    /** The rider's own resistance × cadence → watts table, learned from their recent Samples. */
    private suspend fun knobHints(): KnobHintTable =
        KnobHintTable.learnedFrom(rides.recentSamples(KNOB_HINT_SAMPLE_LIMIT))

    /** The rider's own watts-by-cadence curve at each knob, learned from the recent Samples of each kind of ride. */
    private suspend fun cadenceCurves(): CadenceCurves = CadenceCurves.learnedFrom(
        (WorkoutFamily.entries + null).flatMap { rides.recentSamplesOf(it, CADENCE_CURVE_SAMPLE_LIMIT) },
    )

    /** Deletes the ride [rideId] along with its Samples, pauses and Ride Queue, and its YouTube playlist in the background. */
    private suspend fun deleteWithPlaylist(rideId: Long) {
        val ride = rides.ride(rideId)
        rides.delete(rideId)
        val writer = ridePlaylists ?: return
        if (ride?.playlistId != null) scope.launch { writer.deleteFor(ride) }
    }

    /** The ride [rideId], if it is still Incomplete. */
    private suspend fun incompleteRide(rideId: Long): Ride? =
        rides.ride(rideId)?.takeIf { it.status == RideStatus.Incomplete }

    /** Runs [action] on the ride under way, if there is one. */
    private fun withRide(action: suspend (RideInProgress) -> Unit) = locked {
        val riding = _state.value as? RideHubState.Riding ?: return@locked
        action(riding.ride)
    }

    /** Runs [change] in [scope], one state change at a time. */
    private fun locked(change: suspend () -> Unit) {
        scope.launch { changing.withLock { change() } }
    }
}
