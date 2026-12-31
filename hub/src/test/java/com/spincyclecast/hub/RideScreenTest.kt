package com.spincyclecast.hub

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import com.spincyclecast.hub.debug.TelemetrySourceChoice
import com.spincyclecast.hub.queue.PlaylistFailure
import com.spincyclecast.hub.queue.QueuedVideo
import com.spincyclecast.hub.queue.RidePlaylist
import com.spincyclecast.hub.ride.Change
import com.spincyclecast.hub.ride.Direction
import com.spincyclecast.hub.ride.KnobHint
import com.spincyclecast.hub.ride.LiveNumbers
import com.spincyclecast.hub.ride.SignalState
import com.spincyclecast.hub.ride.StepCue
import com.spincyclecast.hub.ride.StepReadout
import com.spincyclecast.hub.telemetry.ConnectionState
import com.spincyclecast.hub.tv.TvOverlay
import com.spincyclecast.hub.tv.TvStatus
import com.spincyclecast.hub.workout.CadenceBand
import com.spincyclecast.hub.workout.StepKind
import com.spincyclecast.hub.workout.WattBand
import com.spincyclecast.hub.workout.WorkoutStep
import com.spincyclecast.shared.OverlaySide
import com.spincyclecast.shared.PlaylistStatus
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The Ride Screen's status chips, time left, Ride Queue notices, overlay pad and fit on a small phone. */
// The Ride Screen is landscape only; on a phone-sized landscape screen every control has room.
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w800dp-h400dp-land")
class RideScreenTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `no TV Companion found says so`() {
        show(TvStatus.NotFound)

        compose.onNodeWithText("TV: not found").assertIsDisplayed()
    }

    @Test
    fun `a TV Companion receiving the ride shows as connected`() {
        show(TvStatus.Connected)

        compose.onNodeWithText("TV: connected").assertIsDisplayed()
    }

    @Test
    fun `a TV Companion on another protocol version asks for it to be updated`() {
        show(TvStatus.UpdateNeeded)

        compose.onNodeWithText("Update the TV Companion").assertIsDisplayed()
    }

    @Test
    fun `the TV playing the ride's playlist says so`() {
        show(TvStatus.Connected, tvPlaylistStatus = PlaylistStatus.Opened)

        compose.onNodeWithText("TV: playing the Ride Queue").assertIsDisplayed()
    }

    @Test
    fun `a TV that couldn't open the playlist says so`() {
        show(TvStatus.Connected, tvPlaylistStatus = PlaylistStatus.Failed)

        compose.onNodeWithText("TV couldn't open the Ride Queue").assertIsDisplayed()
    }

    @Test
    fun `videos dropped before the playlist was written are named`() {
        val gone = listOf(video("Opening traps"), video("Endgame drills"))

        show(TvStatus.Connected, playlist = RidePlaylist.Ready("PLride", dropped = gone))

        compose.onNodeWithText("Dropped 2 videos YouTube no longer plays: Opening traps, Endgame drills").assertIsDisplayed()
    }

    @Test
    fun `a write that failed for want of a sign-in says to sign in again`() =
        assertFailureSays(PlaylistFailure.SignInNeeded, "Sign in to YouTube again")

    @Test
    fun `a write that failed on the quota says the daily limit is used up`() =
        assertFailureSays(PlaylistFailure.QuotaUsedUp, "YouTube's daily limit is used up")

    @Test
    fun `a write that never reached YouTube says so`() =
        assertFailureSays(PlaylistFailure.Unreachable, "Couldn't reach YouTube")

    @Test
    fun `a write YouTube refused gives the status`() =
        assertFailureSays(PlaylistFailure.Refused(409), "YouTube refused (409)")

    @Test
    fun `Try again writes a failed Ride Queue again`() {
        var tries = 0
        show(TvStatus.Connected, playlist = RidePlaylist.Failed(PlaylistFailure.SignInNeeded), onTryPlaylistAgain = { tries++ })

        compose.onNodeWithText("Try again").performClick()

        assertEquals(1, tries)
    }

    @Test
    fun `Try again is gone while writing and once the playlist is ready`() {
        var playlist by mutableStateOf<RidePlaylist>(RidePlaylist.Writing())
        show(TvStatus.Connected, playlistNow = { playlist })

        compose.onNodeWithText("Try again").assertDoesNotExist()
        playlist = RidePlaylist.Ready("PLride")
        compose.onNodeWithText("Try again").assertDoesNotExist()
    }

    @Test
    fun `videos YouTube wouldn't take into the playlist are named`() {
        show(TvStatus.Connected, playlist = RidePlaylist.Ready("PLride", notAdded = listOf(video("Endgame drills"))))

        compose.onNodeWithText("Couldn't add 1 video: Endgame drills").assertIsDisplayed()
    }

    private fun assertFailureSays(reason: PlaylistFailure, message: String) {
        show(TvStatus.NotFound, playlist = RidePlaylist.Failed(reason))

        compose.onNodeWithText(message).assertIsDisplayed()
    }

    @Test
    fun `each arrow of the overlay pad docks the overlay to its side`() {
        val docked = mutableListOf<OverlaySide>()
        show(TvStatus.Connected, onDockOverlay = { docked += it })

        listOf("left", "top", "right", "bottom").forEach { compose.onNodeWithContentDescription("Dock the overlay $it").performClick() }

        assertEquals(listOf(OverlaySide.Left, OverlaySide.Top, OverlaySide.Right, OverlaySide.Bottom), docked)
    }

    @Test
    fun `the pad marks the side the overlay is on`() {
        show(TvStatus.Connected, overlay = TvOverlay(OverlaySide.Top, visible = true))

        compose.onNodeWithContentDescription("Dock the overlay top").assertIsSelected()
        compose.onNodeWithContentDescription("Dock the overlay right").assertIsNotSelected()
    }

    @Test
    fun `the centre of the pad hides a showing overlay and shows a hidden one`() {
        var toggles = 0
        var overlay by mutableStateOf(TvOverlay(OverlaySide.Right, visible = true))
        show(TvStatus.Connected, overlay = { overlay }, onToggleOverlay = { toggles++ })

        compose.onNodeWithText("Hide overlay").performClick()
        overlay = TvOverlay(OverlaySide.Right, visible = false)
        compose.onNodeWithText("Show overlay").performClick()

        assertEquals(2, toggles)
    }

    @Test
    fun `the show and hide toggle greys out while the TV lacks the overlay permission`() {
        show(TvStatus.Connected, overlay = TvOverlay(OverlaySide.Right, visible = false, permissionMissing = true))

        compose.onNodeWithText("Show overlay").assertIsNotEnabled()
        compose.onNodeWithText("TV needs the overlay permission").assertIsDisplayed()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w891dp-h411dp-land")
    fun `the overlay pad takes about half the controls strip`() = assertPadTakesHalfTheStrip()

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w800dp-h360dp-land")
    fun `on a small phone the overlay pad still takes about half the controls strip`() = assertPadTakesHalfTheStrip()

    // The sizes to beat are what each arrow measured when Pause was the largest button (#118).
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w891dp-h411dp-land")
    fun `every arrow of the overlay pad is a larger target than beside a large Pause`() {
        showWorkout { RidePlaylist.NoQueue() }

        for ((side, areaBefore) in listOf("left" to 64 * 61, "right" to 64 * 61, "top" to 88 * 61, "bottom" to 88 * 61)) {
            val arrow = arrow(side).bounds()
            val area = (arrow.right - arrow.left).value * (arrow.bottom - arrow.top).value
            assertTrue(area > areaBefore, "the $side arrow is $arrow")
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w891dp-h411dp-land")
    fun `the overlay pad is laid out like the TV, each arrow where the overlay goes`() {
        showWorkout { RidePlaylist.NoQueue() }

        val left = arrow("left").bounds()
        val right = arrow("right").bounds()
        val top = arrow("top").bounds()
        val bottom = arrow("bottom").bounds()
        val toggle = button("Hide overlay").bounds()
        for (side in listOf(left, right)) {
            assertDpEquals(top.top, side.top, "a side arrow starts at the pad's top")
            assertDpEquals(bottom.bottom, side.bottom, "a side arrow ends at the pad's bottom")
        }
        for (stacked in listOf(top, bottom)) {
            assertDpEquals(toggle.left, stacked.left, "▲ and ▼ line up with show or hide")
            assertDpEquals(toggle.right, stacked.right, "▲ and ▼ line up with show or hide")
            assertDpEquals(toggle.bottom - toggle.top, stacked.bottom - stacked.top, "▲ and ▼ are as tall as show or hide")
        }
        assertTrue(left.right <= toggle.left && toggle.right <= right.left, "show or hide sits between ◀ and ▶")
        assertTrue(top.bottom <= toggle.top && toggle.bottom <= bottom.top, "show or hide sits between ▲ and ▼")
    }

    @Test
    fun `Pause and Resume are the same size in the same place, as tall as the controls strip`() {
        var paused by mutableStateOf(false)
        show(TvStatus.Connected, paused = { paused })
        val pause = button("Pause").bounds()

        paused = true

        assertEquals(pause, button("Resume").bounds())
        assertDpEquals(arrow("left").bounds().top, pause.top, "Pause starts at the strip's top")
        assertDpEquals(button("End ride").bounds().bottom, pause.bottom, "Pause ends at the strip's bottom")
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w800dp-h360dp-land")
    fun `on a small phone every big button's label keeps to one line`() {
        var paused by mutableStateOf(false)
        var overlay by mutableStateOf(TvOverlay(OverlaySide.Right, visible = true))
        show(TvStatus.Connected, overlay = { overlay }, paused = { paused })

        listOf("Hide overlay", "Skip video", "End ride").forEach(::assertOneLine)
        paused = true
        overlay = TvOverlay(OverlaySide.Right, visible = false)

        listOf("Show overlay", "Resume").forEach(::assertOneLine)
    }

    private fun assertPadTakesHalfTheStrip() {
        showWorkout { RidePlaylist.NoQueue() }

        val padStart = arrow("left").bounds().left
        val pad = arrow("right").bounds().right - padStart
        val strip = button("End ride").bounds().right - padStart
        val pause = button("Pause").bounds().let { it.right - it.left }
        assertTrue(pad > pause, "the pad is $pad wide, Pause $pause")
        assertTrue(pad / strip in 0.45f..0.55f, "the pad is $pad of a $strip strip")
    }

    private fun assertOneLine(text: String) {
        val layout = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(text).assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layout) }
        assertEquals(1, layout.single().lineCount, "$text is one line")
    }

    private fun arrow(side: String) = compose.onNodeWithContentDescription("Dock the overlay $side")

    private fun button(label: String) = compose.onNode(hasClickAction() and hasText(label))

    private fun SemanticsNodeInteraction.bounds(): DpRect = getUnclippedBoundsInRoot()

    // Weighted sizes are whole pixels, so shares of one width can differ by one.
    private fun assertDpEquals(expected: Dp, actual: Dp, message: String) =
        assertTrue(abs(expected.value - actual.value) <= 1f, "$message: expected $expected, was $actual")

    @Test
    fun `Skip video skips the video playing on the TV`() {
        var skips = 0
        show(TvStatus.Connected, tvPlaylistStatus = PlaylistStatus.Opened, onSkipVideo = { skips++ })

        compose.onNodeWithText("Skip video").performClick()

        assertEquals(1, skips)
    }

    @Test
    fun `Skip video greys out with no TV found`() {
        show(TvStatus.NotFound)

        compose.onNodeWithText("Skip video").assertIsNotEnabled()
    }

    @Test
    fun `Skip video greys out while the TV has no Ride Queue playing`() {
        show(TvStatus.Connected, tvPlaylistStatus = PlaylistStatus.None)

        compose.onNodeWithText("Skip video").assertIsNotEnabled()
    }

    @Test
    fun `the compact row shows the time left in the ride`() {
        show(TvStatus.Connected, secondsRidden = 600, plannedLengthSeconds = 1800)

        compose.onNodeWithText("Left").assertIsDisplayed()
        compose.onNodeWithText("20:00").assertIsDisplayed()
    }

    @Test
    fun `a Free Ride has no length, so its time left is blank`() {
        // Every other number has a value, so the one blank is the time left.
        val numbers = LiveNumbers(watts = 135, cadenceRpm = 88.0, resistance = 30, heartRateBpm = 125)

        show(TvStatus.Connected, numbers = numbers, secondsRidden = 600, plannedLengthSeconds = null)

        compose.onNodeWithText("Left").assertIsDisplayed()
        compose.onNodeWithText(NO_VALUE).assertIsDisplayed()
    }

    @Test
    fun `the Ride Screen shows which links are up`() {
        show(
            TvStatus.Connected,
            numbers = LiveNumbers(bike = ConnectionState.Connected, hrStrap = ConnectionState.Connected),
        )

        compose.onNodeWithText("Bike connected").assertIsDisplayed()
        compose.onNodeWithText("HR Strap connected").assertIsDisplayed()
    }

    @Test
    fun `a link that is down shows as not connected`() {
        show(
            TvStatus.Connected,
            numbers = LiveNumbers(bike = ConnectionState.Disconnected, hrStrap = ConnectionState.Disconnected),
        )

        compose.onNodeWithText("Bike not connected").assertIsDisplayed()
        compose.onNodeWithText("HR Strap not connected").assertIsDisplayed()
    }

    @Test
    fun `a connected device in Signal Lost shows as that on its chip`() {
        show(
            TvStatus.Connected,
            numbers = LiveNumbers(bike = ConnectionState.Connected, hrStrap = ConnectionState.Connected),
            signal = SignalState(bikeLost = true, hrStrapLost = true),
        )

        compose.onNodeWithText("Bike Signal Lost").assertIsDisplayed()
        compose.onNodeWithText("HR Strap Signal Lost").assertIsDisplayed()
        compose.onNodeWithText("Bike connected").assertDoesNotExist()
        compose.onNodeWithText("HR Strap connected").assertDoesNotExist()
    }

    @Test
    fun `a simulated ride is marked Simulated, paused or not`() {
        var paused by mutableStateOf(false)
        show(TvStatus.Connected, source = TelemetrySourceChoice.Simulated, paused = { paused })

        compose.onNodeWithText("Simulated").assertIsDisplayed()
        paused = true
        compose.onNodeWithText("Resume").assertIsDisplayed()
        compose.onNodeWithText("Simulated").assertIsDisplayed()
    }

    @Test
    fun `a replayed ride is marked Replay`() {
        show(TvStatus.Connected, source = TelemetrySourceChoice.Replay(rideId = 7))

        compose.onNodeWithText("Replay").assertIsDisplayed()
    }

    @Test
    fun `a ride on the real source carries no Sandbox chip`() {
        show(TvStatus.Connected)

        compose.onNodeWithText("Simulated").assertDoesNotExist()
        compose.onNodeWithText("Replay").assertDoesNotExist()
    }

    // The longest chips beside the Sandbox chip still share one line each.
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w800dp-h360dp-land")
    fun `on a small phone a Sandbox ride's chips each keep to one line`() {
        show(
            TvStatus.Connected,
            source = TelemetrySourceChoice.Simulated,
            tvPlaylistStatus = PlaylistStatus.Failed,
            numbers = LiveNumbers(bike = ConnectionState.Disconnected, hrStrap = ConnectionState.Disconnected),
        )

        for (chip in listOf("Simulated", "Bike not connected", "HR Strap not connected", "TV couldn't open the Ride Queue")) {
            val layout = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(chip).assertIsDisplayed()
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layout) }
            assertEquals(1, layout.single().lineCount, "$chip is one line")
        }
    }

    // Native graphics measures text as the phone does, so wrapping shows up.
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w800dp-h360dp-land")
    fun `on a small phone the chips leave the step readout one line and the controls on screen`() {
        val watts = WattBand(133, 147)
        show(
            TvStatus.Connected,
            tvPlaylistStatus = PlaylistStatus.Opened,
            numbers = LiveNumbers(bike = ConnectionState.Connected, hrStrap = ConnectionState.Connected),
            steps = listOf(WorkoutStep(0, 1800, StepKind.EnduranceBlock, watts, CadenceBand(80, 95))),
            cue = StepCue(
                StepReadout(StepKind.EnduranceBlock, watts, secondsLeft = 1200),
                KnobHint(knob = 38, cadenceRpm = 85),
                secondsInBand = 240,
                change = Change.Knob(Direction.Up, 38),
            ),
        )

        val layout = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText("20:00 left", substring = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layout) }
        assertEquals(1, layout.single().lineCount, "the step readout is one line")
        compose.onNodeWithText("Pause").assertIsDisplayed()
        compose.onNodeWithText("Hide overlay").assertIsDisplayed()
    }

    // Native graphics measures text as the phone does, so wrapping shows up.
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w800dp-h360dp-land")
    fun `a matched step's readout shows its Cadence Band on one line in place of the knob hint`() {
        val watts = WattBand(169, 202)
        show(
            TvStatus.Connected,
            steps = listOf(WorkoutStep(0, 600, StepKind.Interval, watts, CadenceBand(90, 105))),
            cue = StepCue(
                StepReadout(StepKind.Interval, watts, secondsLeft = 42),
                knobHint = null,
                secondsInBand = 18,
                change = Change.Cadence(Direction.Up, 99),
                matched = true,
                cadenceBand = CadenceBand(99, 106),
            ),
        )

        val layout = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText("Interval · 169–202 W · 99–106 rpm · 0:42 left")
            .assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layout) }
        assertEquals(1, layout.single().lineCount)
        compose.onNodeWithText("Spin up to 99 rpm").assertIsDisplayed()
    }

    @Test
    fun `with no Cadence Band a matched step's readout shows watts only`() {
        val watts = WattBand(169, 202)
        show(
            TvStatus.Connected,
            steps = listOf(WorkoutStep(0, 600, StepKind.Interval, watts, CadenceBand(90, 105))),
            cue = StepCue(
                StepReadout(StepKind.Interval, watts, secondsLeft = 42),
                knobHint = null,
                secondsInBand = 18,
                change = null,
                matched = true,
            ),
        )

        compose.onNodeWithText("Interval · 169–202 W · 0:42 left").assertIsDisplayed()
        compose.onNodeWithText("rpm", substring = true).assertDoesNotExist()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w800dp-h360dp-land")
    fun `on a small phone a failed write's message and Try again fit and leave every control its room`() {
        showWorkout { RidePlaylist.Failed(PlaylistFailure.QuotaUsedUp) }

        compose.onNodeWithText("YouTube's daily limit is used up").assertIsDisplayed()
        compose.onNodeWithText("Try again").assertIsDisplayed()
        controls().forEach { it.assertIsDisplayed().assertHeightIsAtLeast(32.dp) }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w800dp-h360dp-land")
    fun `on a small phone a dropped video named as well pushes no control off screen`() {
        showWorkout { RidePlaylist.Failed(PlaylistFailure.QuotaUsedUp, dropped = listOf(video("Opening traps"))) }

        compose.onNodeWithText("Try again").assertIsDisplayed()
        assertControlsFit()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w800dp-h360dp-land")
    fun `on a small phone a long list of videos pushes no control off screen, and scrolls to its end`() {
        val many = (1..12).map { video("A long video title, number $it") }
        var playlist by mutableStateOf<RidePlaylist>(RidePlaylist.Failed(PlaylistFailure.QuotaUsedUp, dropped = many))
        showWorkout { playlist }
        assertControlsFit()

        playlist = RidePlaylist.Ready("PLride", dropped = many, notAdded = many)

        assertControlsFit()
        compose.onNodeWithText("Couldn't add 12 videos", substring = true).performScrollTo().assertIsDisplayed()
    }

    private fun assertControlsFit() = controls().forEach {
        it.assertIsDisplayed().assertHeightIsAtLeast(20.dp)
        assertTrue(it.getUnclippedBoundsInRoot().bottom <= 360.dp)
    }

    /** A Workout, with no bike or HR Strap so their chips are at their widest, whose queue is [playlist]. */
    private fun showWorkout(playlist: () -> RidePlaylist) {
        val watts = WattBand(133, 147)
        show(
            TvStatus.NotFound,
            playlistNow = playlist,
            steps = listOf(WorkoutStep(0, 1800, StepKind.EnduranceBlock, watts, CadenceBand(80, 95))),
            cue = StepCue(
                StepReadout(StepKind.EnduranceBlock, watts, secondsLeft = 1200),
                KnobHint(knob = 38, cadenceRpm = 85),
                secondsInBand = 240,
                change = Change.Knob(Direction.Up, 38),
            ),
        )
    }

    private fun controls() =
        listOf("left", "top", "right", "bottom").map { compose.onNodeWithContentDescription("Dock the overlay $it") } +
            listOf("Hide overlay", "Pause", "Skip video", "End ride").map { compose.onNode(hasClickAction() and hasText(it)) }

    private fun show(
        tvStatus: TvStatus,
        overlay: TvOverlay,
    ) = show(tvStatus, overlay = { overlay })

    private fun video(title: String) = QueuedVideo(title, title, "Chess Club", 600, live = false, fallbackChannel = false)

    private fun show(
        tvStatus: TvStatus,
        tvPlaylistStatus: PlaylistStatus? = null,
        playlist: RidePlaylist = RidePlaylist.NoQueue(),
        playlistNow: () -> RidePlaylist = { playlist },
        onTryPlaylistAgain: () -> Unit = {},
        overlay: () -> TvOverlay = { TvOverlay(OverlaySide.Right, visible = true) },
        numbers: LiveNumbers = LiveNumbers(),
        secondsRidden: Int = 0,
        plannedLengthSeconds: Int? = null,
        steps: List<WorkoutStep> = emptyList(),
        cue: StepCue? = null,
        signal: SignalState = SignalState(),
        onDockOverlay: (OverlaySide) -> Unit = {},
        onToggleOverlay: () -> Unit = {},
        onSkipVideo: () -> Unit = {},
        source: TelemetrySourceChoice = TelemetrySourceChoice.Real,
        paused: () -> Boolean = { false },
    ) {
        compose.setContent {
            MaterialTheme {
                RideScreen(
                    numbers = numbers,
                    secondsRidden = secondsRidden,
                    paused = paused(),
                    signal = signal,
                    steps = steps,
                    cue = cue,
                    tvStatus = tvStatus,
                    plannedLengthSeconds = plannedLengthSeconds,
                    tvPlaylistStatus = tvPlaylistStatus,
                    playlist = playlistNow(),
                    onTryPlaylistAgain = onTryPlaylistAgain,
                    overlay = overlay(),
                    onDockOverlay = onDockOverlay,
                    onToggleOverlay = onToggleOverlay,
                    onSkipVideo = onSkipVideo,
                    source = source,
                    onPause = {},
                    onResume = {},
                    onEndRide = {},
                )
            }
        }
    }
}
