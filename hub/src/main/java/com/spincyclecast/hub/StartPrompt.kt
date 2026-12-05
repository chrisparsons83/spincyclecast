package com.spincyclecast.hub

import android.content.Context
import com.spincyclecast.hub.workout.WeekStatus
import com.spincyclecast.hub.workout.WeeklyPlan

/** The Start Prompt's wording: the week's status, then one line of advice. */
data class StartPrompt(val headline: String, val advice: String)

/**
 * The Start Prompt's wording for [plan], in the five wordings: on pace,
 * behind, last day, done, and back after a gap.
 */
fun startPrompt(context: Context, plan: WeeklyPlan): StartPrompt = when (val status = plan.status) {
    WeekStatus.OnPace -> StartPrompt(
        headline = progress(context, plan),
        advice = context.getString(R.string.week_advice_on_pace, context.getString(familyNameRes(plan.suggestedFamily))),
    )
    WeekStatus.Behind -> StartPrompt(
        headline = progress(context, plan),
        advice = context.getString(
            R.string.week_advice_behind,
            plan.daysLeft,
            plan.possibleRides,
            context.getString(familyNameRes(plan.suggestedFamily)),
        ),
    )
    is WeekStatus.LastDay -> StartPrompt(
        headline = context.getString(R.string.week_status_last_day, plan.ridesThisWeek.size),
        advice = if (status.weeksInARow > 0) {
            context.getString(R.string.week_advice_last_day_run, status.weeksInARow)
        } else {
            context.getString(R.string.week_advice_last_day)
        },
    )
    WeekStatus.Done -> StartPrompt(
        headline = context.getString(R.string.week_status_done),
        advice = context.getString(R.string.week_advice_done),
    )
    is WeekStatus.AfterGap -> StartPrompt(
        headline = context.getString(R.string.week_status_gap, status.daysSinceLastRide),
        advice = context.getString(R.string.week_advice_after_gap),
    )
}

/** "2 of 4 · 4 days left" for the week so far. */
private fun progress(context: Context, plan: WeeklyPlan): String {
    val daysLeft = context.resources.getQuantityString(R.plurals.week_days_left, plan.daysLeft, plan.daysLeft)
    return context.getString(R.string.week_status_progress, plan.ridesThisWeek.size, daysLeft)
}
