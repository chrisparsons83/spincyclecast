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
import com.spincyclecast.hub.queue.Feed
import com.spincyclecast.hub.queue.FeedFilter
import com.spincyclecast.hub.queue.LengthFilter
import com.spincyclecast.hub.queue.LoadStatus
import com.spincyclecast.hub.queue.QueuedVideo
import com.spincyclecast.hub.queue.Video
import com.spincyclecast.hub.queue.toQueuedVideo
import com.spincyclecast.hub.ride.Change
import com.spincyclecast.hub.ride.Direction
import com.spincyclecast.hub.ride.KnobHint
import com.spincyclecast.hub.ride.LiveNumbers
import com.spincyclecast.hub.ride.RideSummary
import com.spincyclecast.hub.ride.SignalState
import com.spincyclecast.hub.ride.StepCue
import com.spincyclecast.hub.ride.StepReadout
import com.spincyclecast.hub.settings.DefaultLengths
import com.spincyclecast.hub.storage.SteadyWattsChange
import com.spincyclecast.hub.storage.SteadyWattsChangeReason
import com.spincyclecast.hub.storage.WorkoutFamily
import com.spincyclecast.hub.telemetry.ConnectionState
import com.spincyclecast.hub.tv.TvStatus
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
                KnobHint(knob = 40, cadenceRpm = 95),
                secondsInBand = 18,
                change = Change.Knob(Direction.Up, 40),
            ),
            tvStatus = TvStatus.Connected,
            onPause = {},
            onResume = {},
            onEndRide = {},
            plannedLengthSeconds = 30 * 60,
        )
    }

    @Test
    fun `summary after a ride`() = capture("summary") {
        val steps = generateWorkout(WorkoutFamily.Endurance, null, 45, steadyWatts, nudgeWatts = 0)
        SummaryScreen(
            RideSummary(
                secondsRidden = 45 * 60, kilojoules = 358.0, kilocalories = 356.0, averageWatts = 132.6, peakWatts = 163,
                averageHeartRateBpm = 124.2, maxHeartRateBpm = 136, averageCadenceRpm = 86.8,
                stepSecondsInBand = steps.map { it.lengthSeconds * 9 / 10 }, wattsAtTargetHr = 138.4,
            ),
            offersDiscard = false,
            workoutFamily = WorkoutFamily.Endurance,
            workoutShape = null,
            steps = steps,
            nudgedSteadyWatts = steadyWatts,
            steadyWattsOffer = null,
            notEvidence = null,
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

/** The same phone on its side, as the Ride Screen is. */
private const val LANDSCAPE = "en-rUS-w891dp-h411dp-land-xhdpi"
