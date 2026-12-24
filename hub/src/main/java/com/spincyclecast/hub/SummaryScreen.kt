package com.spincyclecast.hub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.spincyclecast.design.GlassButton
import com.spincyclecast.design.GradientButton
import com.spincyclecast.design.Palette
import com.spincyclecast.design.withTabularFigures
import com.spincyclecast.hub.ride.RideSummary
import com.spincyclecast.hub.storage.WorkoutFamily
import com.spincyclecast.hub.workout.CadenceBand
import com.spincyclecast.hub.workout.EVIDENCE_RIDES
import com.spincyclecast.hub.workout.NotEvidence
import com.spincyclecast.hub.workout.SteadyWattsOffer
import com.spincyclecast.hub.workout.SteadyWattsOfferAnswer
import com.spincyclecast.hub.workout.SteadyWattsOfferReason
import com.spincyclecast.hub.workout.StepKind
import com.spincyclecast.hub.workout.WattBand
import com.spincyclecast.hub.workout.WorkoutShape
import com.spincyclecast.hub.workout.WorkoutStep
import kotlin.math.roundToInt

/** The summary of an [ended] ride, as the Ride Hub or History hands it over. */
@Composable
fun SummaryScreen(
    ended: RideHubState.Ended,
    onAnswerSteadyWattsOffer: (SteadyWattsOfferAnswer) -> Unit,
    onDone: () -> Unit,
    onDelete: () -> Unit,
) = SummaryScreen(
    summary = ended.summary,
    offersDiscard = ended.offersDiscard,
    workoutFamily = ended.workoutFamily,
    workoutShape = ended.workoutShape,
    steps = ended.steps,
    nudgedSteadyWatts = ended.nudgedSteadyWatts,
    steadyWattsOffer = ended.steadyWattsOffer,
    notEvidence = ended.notEvidence,
    onAnswerSteadyWattsOffer = onAnswerSteadyWattsOffer,
    onDone = onDone,
    onDelete = onDelete,
)

/**
 * How the ride just ended went (portrait); Done goes back to the start. A ride
 * under five minutes is offered for discard first, and any ride can be deleted.
 * A Workout adds its step profile and each step's time in band, and an
 * Endurance ride its Watts at Target HR. A Steady Watts offer leads, and
 * becomes a one-line confirmation once answered; a ride that can't change
 * Steady Watts says so quietly.
 */
@Composable
fun SummaryScreen(
    summary: RideSummary,
    offersDiscard: Boolean,
    workoutFamily: WorkoutFamily?,
    workoutShape: WorkoutShape?,
    steps: List<WorkoutStep>,
    nudgedSteadyWatts: Int?,
    steadyWattsOffer: SteadyWattsOffer?,
    notEvidence: NotEvidence?,
    onAnswerSteadyWattsOffer: (SteadyWattsOfferAnswer) -> Unit,
    onDone: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ScreenOrientation(Orientation.Portrait)
    var confirmingDiscard by rememberSaveable { mutableStateOf(offersDiscard) }
    var confirmingDelete by rememberSaveable { mutableStateOf(false) }
    Surface(modifier.fillMaxSize(), color = Color.Transparent) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).windowInsetsPadding(ScreenBodyInsets).padding(PAGE_PADDING),
            verticalArrangement = Arrangement.spacedBy(CARD_GAP),
        ) {
            ScreenHeader(stringResource(R.string.ride_summary))
            if (steadyWattsOffer != null) SteadyWattsOfferCard(steadyWattsOffer, onAnswerSteadyWattsOffer)
            SectionCard {
                Text(
                    if (workoutFamily == null) stringResource(R.string.free_ride) else workoutName(workoutFamily, workoutShape),
                    style = MaterialTheme.typography.titleMedium,
                )
                Stat(stringResource(R.string.time), formatDuration(summary.secondsRidden))
                Stat(
                    stringResource(R.string.work),
                    "${summary.kilojoules.roundToInt()} kJ · ${summary.kilocalories.roundToInt()} kcal",
                )
                if (summary.estimatedSeconds > 0) {
                    Text(
                        stringResource(R.string.includes_estimated, summary.estimatedSeconds),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Palette.TextSecondary,
                    )
                }
                Stat(
                    stringResource(R.string.watts_avg_peak),
                    "${summary.averageWatts.rounded()} · ${summary.peakWatts ?: NO_VALUE} W",
                )
                Stat(
                    stringResource(R.string.heart_rate_avg_max),
                    "${summary.averageHeartRateBpm.rounded()} · ${summary.maxHeartRateBpm ?: NO_VALUE} bpm",
                )
                Stat(stringResource(R.string.cadence_avg), "${summary.averageCadenceRpm.rounded()} rpm")
                if (workoutFamily == WorkoutFamily.Endurance) {
                    Stat(stringResource(R.string.watts_at_target_hr), "${summary.wattsAtTargetHr.rounded()} W")
                }
                if (notEvidence != null && steadyWattsOffer == null) {
                    Text(
                        notEvidenceText(notEvidence, workoutFamily),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Palette.TextSecondary,
                    )
                }
            }
            if (steps.isNotEmpty() && nudgedSteadyWatts != null) {
                SectionCard {
                    StepProfile(steps, nudgedSteadyWatts, Modifier.fillMaxWidth().height(80.dp))
                    Text(stringResource(R.string.time_in_band), style = MaterialTheme.typography.titleMedium)
                    steps.forEachIndexed { index, step ->
                        val inBand = summary.stepSecondsInBand.getOrNull(index) ?: 0
                        Stat(
                            "${stepName(step.kind)} · ${formatWattBand(step.watts)}",
                            stringResource(R.string.in_band_of, formatDuration(inBand), formatDuration(step.lengthSeconds)),
                        )
                    }
                }
            }
            PrimaryButton(stringResource(R.string.done), onDone)
            TextButton(onClick = { confirmingDelete = true }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.delete_ride), color = Palette.LostText)
            }
        }
    }
    if (confirmingDiscard) {
        ConfirmDialog(
            title = stringResource(R.string.discard_ride_question),
            safeLabel = stringResource(R.string.save),
            destructiveLabel = stringResource(R.string.discard),
            onSafe = { confirmingDiscard = false },
            onDestructive = {
                confirmingDiscard = false
                onDelete()
            },
        )
    }
    if (confirmingDelete) {
        ConfirmDialog(
            title = stringResource(R.string.delete_ride_question),
            safeLabel = stringResource(R.string.cancel),
            destructiveLabel = stringResource(R.string.delete),
            onSafe = { confirmingDelete = false },
            onDestructive = {
                confirmingDelete = false
                onDelete()
            },
        )
    }
}

/** The offer with its evidence and Accept / Not now, or a one-line confirmation once answered. */
@Composable
internal fun SteadyWattsOfferCard(offer: SteadyWattsOffer, onAnswer: (SteadyWattsOfferAnswer) -> Unit) {
    val raise = offer.toWatts > offer.fromWatts
    when (offer.answer) {
        SteadyWattsOfferAnswer.Accepted -> SectionCard {
            Text(
                stringResource(
                    if (raise) R.string.steady_watts_raised else R.string.steady_watts_lowered,
                    offer.fromWatts,
                    offer.toWatts,
                ),
                style = MaterialTheme.typography.titleMedium,
            )
        }
        SteadyWattsOfferAnswer.NotNow -> SectionCard {
            Text(stringResource(R.string.steady_watts_kept, offer.fromWatts), style = MaterialTheme.typography.titleMedium)
        }
        null -> SectionCard {
            Text(
                stringResource(
                    if (raise) R.string.raise_steady_watts_question else R.string.lower_steady_watts_question,
                    offer.fromWatts,
                    offer.toWatts,
                ),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(offerEvidence(offer), style = MaterialTheme.typography.bodyMedium, color = Palette.TextSecondary)
            Row(horizontalArrangement = Arrangement.spacedBy(CARD_GAP)) {
                GradientButton(onClick = { onAnswer(SteadyWattsOfferAnswer.Accepted) }, modifier = Modifier.height(48.dp)) {
                    Text(stringResource(R.string.accept))
                }
                GlassButton(onClick = { onAnswer(SteadyWattsOfferAnswer.NotNow) }, modifier = Modifier.height(48.dp)) {
                    Text(stringResource(R.string.not_now))
                }
            }
        }
    }
}

/** Why the offer was made: the evidence behind it, or the break before this ride. */
@Composable
private fun offerEvidence(offer: SteadyWattsOffer): String = when (offer.reason) {
    SteadyWattsOfferReason.Evidence ->
        stringResource(R.string.offer_evidence, offer.evidenceWatts?.roundToInt() ?: offer.toWatts, EVIDENCE_RIDES)
    SteadyWattsOfferReason.GapCut -> stringResource(R.string.offer_gap_cut, offer.daysOff ?: 0)
}

/** The quiet line on a ride that can't change Steady Watts. */
@Composable
private fun notEvidenceText(notEvidence: NotEvidence, family: WorkoutFamily?): String = when (notEvidence) {
    NotEvidence.FreeRide -> stringResource(R.string.not_evidence_free_ride)
    NotEvidence.IntensityFamily ->
        stringResource(R.string.not_evidence_intensity, family?.let { familyName(it) } ?: NO_VALUE)
    NotEvidence.Nudged -> stringResource(R.string.not_evidence_nudged)
    NotEvidence.NoHrStrap -> stringResource(R.string.not_evidence_no_hr_strap)
    NotEvidence.NoWattsAtTargetHr -> stringResource(R.string.not_evidence_no_watts_at_target_hr)
}

@Composable
private fun Stat(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = Palette.TextSecondary)
        Text(value, style = MaterialTheme.typography.bodyMedium.withTabularFigures(), fontWeight = FontWeight.SemiBold)
    }
}

private fun Double?.rounded(): String = this?.roundToInt()?.toString() ?: NO_VALUE

@Preview(widthDp = 360, heightDp = 720)
@Composable
private fun SummaryScreenPreview() {
    RideHubTheme {
        SummaryScreen(
            RideSummary(
                secondsRidden = 2735, kilojoules = 342.0, kilocalories = 340.6, averageWatts = 125.2, peakWatts = 151,
                averageHeartRateBpm = 123.6, maxHeartRateBpm = 131, averageCadenceRpm = 86.4,
                estimatedSeconds = 12, stepSecondsInBand = listOf(470, 2700, 295), wattsAtTargetHr = 131.4,
            ),
            offersDiscard = false,
            workoutFamily = WorkoutFamily.Endurance,
            workoutShape = null,
            steps = listOf(
                WorkoutStep(0, 480, StepKind.WarmUp, WattBand(77, 91), CadenceBand(80, 95)),
                WorkoutStep(480, 3300, StepKind.EnduranceBlock, WattBand(133, 147), CadenceBand(80, 95)),
                WorkoutStep(3300, 3600, StepKind.CoolDown, WattBand(77, 91), CadenceBand(80, 95)),
            ),
            nudgedSteadyWatts = 140,
            steadyWattsOffer = SteadyWattsOffer(
                fromWatts = 140, toWatts = 135, reason = SteadyWattsOfferReason.Evidence, evidenceWatts = 133.1,
            ),
            notEvidence = null,
            onAnswerSteadyWattsOffer = {},
            onDone = {},
            onDelete = {},
        )
    }
}
