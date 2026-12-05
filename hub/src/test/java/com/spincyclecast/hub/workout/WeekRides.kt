package com.spincyclecast.hub.workout

import com.spincyclecast.hub.storage.Ride
import com.spincyclecast.hub.storage.RideMode
import com.spincyclecast.hub.storage.RideStatus
import com.spincyclecast.hub.storage.WorkoutFamily
import java.time.LocalDate
import java.time.ZoneId

/** A completed ride started at [hour] local time on [date] in [zone]; a null [family] is a Free Ride. */
fun completedRide(
    date: LocalDate,
    family: WorkoutFamily? = WorkoutFamily.Endurance,
    zone: String = "America/Los_Angeles",
    hour: Int = 10,
) = Ride(
    startedAt = date.atTime(hour, 0).atZone(ZoneId.of(zone)).toInstant(),
    timeZone = zone,
    mode = if (family == null) RideMode.FreeRide else RideMode.Workout,
    workoutFamily = family,
    status = RideStatus.Complete,
)

/** A balanced week's four rides on four days running from [start]: Endurance, Intervals, Endurance, Hills. */
fun fourRidesInWeek(start: LocalDate) = listOf(
    completedRide(start),
    completedRide(start.plusDays(1), WorkoutFamily.Intervals),
    completedRide(start.plusDays(2)),
    completedRide(start.plusDays(3), WorkoutFamily.Hills),
)
