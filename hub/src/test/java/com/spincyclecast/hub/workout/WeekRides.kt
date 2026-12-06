package com.spincyclecast.hub.workout

import com.spincyclecast.hub.ride.RideSummary
import com.spincyclecast.hub.storage.Ride
import com.spincyclecast.hub.storage.RideMode
import com.spincyclecast.hub.storage.RideStatus
import com.spincyclecast.hub.storage.WorkoutFamily
import java.time.LocalDate
import java.time.ZoneId

/**
 * A completed ride started at [hour] local time on [date] in [zone]; a null
 * [family] is a Free Ride. Its saved summary has [minutes] ridden, [kcal] and
 * [wattsAtTargetHr].
 */
fun completedRide(
    date: LocalDate,
    family: WorkoutFamily? = WorkoutFamily.Endurance,
    zone: String = "America/Los_Angeles",
    hour: Int = 10,
    id: Long = 0,
    minutes: Int = 45,
    kcal: Double = 400.0,
    wattsAtTargetHr: Double? = null,
) = Ride(
    id = id,
    startedAt = date.atTime(hour, 0).atZone(ZoneId.of(zone)).toInstant(),
    timeZone = zone,
    mode = if (family == null) RideMode.FreeRide else RideMode.Workout,
    workoutFamily = family,
    status = RideStatus.Complete,
    actualLengthSeconds = minutes * 60,
    summary = RideSummary(
        secondsRidden = minutes * 60,
        kilojoules = kcal,
        kilocalories = kcal,
        averageWatts = null,
        peakWatts = null,
        averageHeartRateBpm = null,
        maxHeartRateBpm = null,
        averageCadenceRpm = null,
        wattsAtTargetHr = wattsAtTargetHr,
    ),
)

/** A balanced week's four rides on four days running from [start]: Endurance, Intervals, Endurance, Hills. */
fun fourRidesInWeek(start: LocalDate) = listOf(
    completedRide(start),
    completedRide(start.plusDays(1), WorkoutFamily.Intervals),
    completedRide(start.plusDays(2)),
    completedRide(start.plusDays(3), WorkoutFamily.Hills),
)
