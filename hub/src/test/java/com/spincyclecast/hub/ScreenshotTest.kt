package com.spincyclecast.hub

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import coil3.Image
import coil3.asImage
import com.github.takahirom.roborazzi.captureRoboImage
import com.spincyclecast.hub.history.history
import com.spincyclecast.hub.history.rideTraces
import com.spincyclecast.hub.queue.Feed
import com.spincyclecast.hub.queue.FeedFilter
import com.spincyclecast.hub.queue.LengthFilter
import com.spincyclecast.hub.queue.LoadStatus
import com.spincyclecast.hub.queue.QueuedVideo
import com.spincyclecast.hub.queue.Video
import com.spincyclecast.hub.queue.toQueuedVideo
import com.spincyclecast.hub.ride.Change
import com.spincyclecast.hub.ride.Direction
import com.spincyclecast.hub.ride.LiveNumbers
import com.spincyclecast.hub.ride.SignalState
import com.spincyclecast.hub.ride.StepCue
import com.spincyclecast.hub.ride.StepReadout
import com.spincyclecast.hub.ride.rideSummary
import com.spincyclecast.hub.settings.DefaultLengths
import com.spincyclecast.hub.settings.HrBand
import com.spincyclecast.hub.storage.Sample
import com.spincyclecast.hub.storage.SteadyWattsChange
import com.spincyclecast.hub.storage.SteadyWattsChangeReason
import com.spincyclecast.hub.storage.WorkoutFamily
import com.spincyclecast.hub.telemetry.ConnectionState
import com.spincyclecast.hub.tv.TvStatus
import com.spincyclecast.hub.workout.CadenceBand
import com.spincyclecast.hub.workout.ShapeRotation
import com.spincyclecast.hub.workout.StepKind
import com.spincyclecast.hub.workout.WorkoutShape
import com.spincyclecast.hub.workout.completedRide
import com.spincyclecast.hub.workout.fourRidesInWeek
import com.spincyclecast.hub.workout.generateWorkout
import com.spincyclecast.hub.workout.weeklyPlan
import com.spincyclecast.hub.youtube.Playlist
import com.spincyclecast.shared.OverlaySide
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.test.Test

/**
 * The README's Ride Hub screenshots, from fixed sample data. A plain test run
 * only draws the screens; `./check recordRoborazziDebug` writes the images to
 * `docs/screenshots/hub`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = PORTRAIT)
class ScreenshotTest {

    @get:Rule
    val compose = createComposeRule()

    @get:Rule
    val thumbnails = FakeThumbnails().apply { picture = ::standIn }

    /** Wednesday 2 December 2026. */
    private val today = LocalDate.parse("2026-12-02")
    private val monday = today.minusDays(2)
    private val zone = ZoneId.of("America/Los_Angeles")

    private val steadyWatts = 140

    /** Six weeks of four rides each, then this week's first two, with a slowly rising Watts at Target HR. */
    private val rides = (
        (6L downTo 1L).flatMap { weeksAgo -> fourRidesInWeek(monday.minusWeeks(weeksAgo)) } +
            listOf(completedRide(monday), completedRide(monday.plusDays(1), WorkoutFamily.Intervals))
        ).mapIndexed { index, ride ->
        val endurance = ride.workoutFamily == WorkoutFamily.Endurance
        val summary = ride.summary!!.copy(
            kilocalories = 340.0 + index * 4,
            wattsAtTargetHr = if (endurance) 128.0 + index * 0.5 else null,
        )
        ride.copy(id = index + 1L, summary = summary)
    }

    private val steadyWattsChanges = listOf(
        change(weeksAgo = 3, from = 135, to = steadyWatts, SteadyWattsChangeReason.AcceptedSuggestion),
        change(weeksAgo = 8, from = null, to = 135, SteadyWattsChangeReason.Initial),
    )

    private fun change(weeksAgo: Long, from: Int?, to: Int, reason: SteadyWattsChangeReason) = SteadyWattsChange(
        changedAt = monday.minusWeeks(weeksAgo).atStartOfDay(zone).toInstant(),
        oldWatts = from,
        newWatts = to,
        reason = reason,
    )

    @Test
    fun `wizard step 1 with the Start Prompt`() = capture("wizard") {
        WizardScreen(
            steadyWatts = steadyWatts,
            defaultLengths = DefaultLengths(),
            shapeRotation = ShapeRotation(emptyMap()),
            weeklyPlan = weeklyPlan(rides, today),
            queue = emptyList(),
            overlaySide = OverlaySide.Right,
            onStartRide = {},
            onOpenSettings = {},
            onOpenDebugSettings = {},
            onOpenHistory = {},
            queueBuilder = { _, _ -> },
        )
    }

    @Test
    fun `Ride Queue builder with the coverage meter`() = capture("ride-queue") {
        val feed = listOf(
            video("a", "Rook endgames you must know", "Chess Club", minutes = 18),
            video("b", "Sprint final, full race", "Winter Sports TV", minutes = 22),
            video("c", "Rebuilding a 1970s road bike", "Garage Workshop", minutes = 31),
            video("d", "Ten opening traps", "Chess Club", minutes = 12),
            video("e", "Alpine stage highlights", "Winter Sports TV", minutes = 26),
        )
        RideQueueBuilderScreen(
            sources = BuilderSources(feed = Feed(feed, LoadStatus.Loaded)),
            queue = listOf(feed[0], feed[1]).map { it.toQueuedVideo() } +
                QueuedVideo("live", "Live from the harbour", "Harbour Cam", durationSeconds = 0, live = true, fallbackChannel = true),
            rideLengthSeconds = 45 * 60,
            actions = NoActions,
            onSignIn = {},
            onDone = {},
        )
    }

    @Test
    @Config(qualifiers = LANDSCAPE)
    fun `Ride Screen mid-Workout`() = capture("ride-screen") {
        val steps = generateWorkout(WorkoutFamily.Intervals, WorkoutShape.of(WorkoutFamily.Intervals).first(), 30, steadyWatts, nudgeWatts = 0)
        val step = steps.first { it.kind == StepKind.Interval }
        RideScreen(
            LiveNumbers(
                watts = 172, cadenceRpm = 96.0, resistance = 38, heartRateBpm = 148,
                bike = ConnectionState.Connected, hrStrap = ConnectionState.Connected,
            ),
            secondsRidden = step.startSecond + 25,
            paused = false,
            signal = SignalState(),
            steps = steps,
            cue = StepCue(
                StepReadout(step.kind, step.watts, secondsLeft = step.lengthSeconds - 25),
                knobHint = null,
                secondsInBand = 18,
                change = Change.Cadence(Direction.Up, 99),
                matched = true,
                cadenceBand = CadenceBand(99, 106),
            ),
            tvStatus = TvStatus.Connected,
            onPause = {},
            onResume = {},
            onEndRide = {},
            plannedLengthSeconds = 30 * 60,
        )
    }

    @Test
    @Config(qualifiers = TALL_PORTRAIT)
    fun `summary after a ride`() = capture("summary") {
        val steps = generateWorkout(WorkoutFamily.Endurance, null, 45, steadyWatts, nudgeWatts = 0)
        val samples = madeUpSamples(45 * 60)
        val ride = completedRide(monday).copy(hrBandLowBpm = 120, hrBandHighBpm = 130)
        SummaryScreen(
            rideSummary(samples, steps, HrBand(120, 130)),
            offersDiscard = false,
            workoutFamily = WorkoutFamily.Endurance,
            workoutShape = null,
            steps = steps,
            nudgedSteadyWatts = steadyWatts,
            steadyWattsOffer = null,
            notEvidence = null,
            traces = rideTraces(ride, samples),
            onAnswerSteadyWattsOffer = {},
            onDone = {},
            onDelete = {},
        )
    }

    @Test
    fun `History`() = capture("history") {
        HistoryScreen(
            history = history(rides, steadyWattsChanges, today, zone),
            onStartRide = {},
            onOpenRide = {},
            onBack = {},
        )
    }

    /**
     * A believable Endurance ride: watts easy through the warm-up and
     * cool-down and wandering around the block's target between, HR climbing to
     * follow, and the HR Strap quiet for a while in the middle.
     */
    private fun madeUpSamples(seconds: Int) = (0 until seconds).map { second ->
        val riding = second in 120 until seconds - 120
        val wander = sin(second / 47.0) * 6 + sin(second / 5.0) * 4
        val surge = if (second in 2000 until 2003) 14 else 0
        val watts = (if (riding) 139 else 90) + wander.roundToInt() + surge
        val climb = 1 - exp(-second / 240.0)
        val heartRate = (96 + 30 * climb + sin(second / 130.0) * 4 + sin(second / 29.0)).roundToInt()
        Sample(
            rideId = 1, secondOffset = second, watts = watts, cadenceRpm = 87.0, resistance = 30,
            heartRateBpm = if (second in 1500 until 1590) null else heartRate,
        )
    }

    /** A drawn picture for a video, in its own colour: a sky, a hill and a sun, the same on every run. */
    private fun standIn(address: String): Image {
        val hue = (address.hashCode() * 137).mod(360)
        fun shade(value: Float) = android.graphics.Color.HSVToColor(floatArrayOf(hue.toFloat(), 0.55f, value))
        val bitmap = Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        canvas.drawColor(shade(0.75f))
        paint.color = shade(0.95f)
        canvas.drawCircle(230f, 55f, 26f, paint)
        paint.color = shade(0.45f)
        canvas.drawOval(-80f, 100f, 260f, 300f, paint)
        return bitmap.asImage()
    }

    private fun video(id: String, title: String, channel: String, minutes: Int) =
        Video(id, title, channel, channel, minutes * 60, live = false)

    private fun capture(name: String, screen: @Composable () -> Unit) {
        compose.setContent { RideHubTheme { screen() } }
        compose.onRoot().captureRoboImage("$name.png")
    }

    private object NoActions : BuilderActions {
        override fun refreshFeed() = Unit
        override fun refreshOwnPlaylists() = Unit
        override fun setFilter(filter: FeedFilter) = Unit
        override fun openTab(tab: SourceTab) = Unit
        override fun openChannel(channelId: String, title: String) = Unit
        override fun openPlaylist(playlist: Playlist) = Unit
        override fun search(query: String) = Unit
        override fun searchChannel(query: String) = Unit
        override fun setChannelLength(length: LengthFilter?) = Unit
        override fun loadMore() = Unit
        override fun back() = Unit
        override fun add(video: Video) = Unit
        override fun remove(videoId: String) = Unit
        override fun move(from: Int, to: Int) = Unit
    }
}

/** A tall phone held upright, in US English so dates and numbers record the same everywhere. */
private const val PORTRAIT = "en-rUS-w411dp-h891dp-port-xhdpi"

/** The same phone, tall enough to take in the whole of a long page. */
private const val TALL_PORTRAIT = "en-rUS-w411dp-h1000dp-port-xhdpi"

/** The same phone on its side, as the Ride Screen is. */
private const val LANDSCAPE = "en-rUS-w891dp-h411dp-land-xhdpi"
