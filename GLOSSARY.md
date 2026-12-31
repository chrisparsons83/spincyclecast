# Ride Companion

A personal companion for riding the BowFlex IC Bike SE: it reads live telemetry, runs the workout, and shows video plus telemetry on the TV while the rider controls everything from a phone.

## Devices & screens

**Ride Hub**:
The rider's Android phone during a ride: the one device that reads the bike and heart-rate strap, runs the workout, and controls the TV.
_Avoid_: controller, main app, phone app (when the role is meant)

**TV Companion**:
The small app on the bike TV's Google TV device that receives telemetry from the Ride Hub and draws the Telemetry Overlay, and opens each ride's playlist in YouTube's own TV app; it does not play video itself.
_Avoid_: receiver, TV app, Cast receiver

**Telemetry Overlay**:
The live ride numbers drawn on top of the TV's full-screen video, grouped into tiles and docked to one side of the screen (a strip on the left or right, a band on the top or bottom); the rider moves it to another side, shows it or hides it from the Ride Hub mid-ride.
_Avoid_: sidebar, HUD, panel

**Overscan**:
The outer edge of the picture that a TV crops off by zooming in slightly; the Telemetry Overlay and the Signal Lost banner keep clear of it.
_Avoid_: zoom, safe area, bezel

**Overlay Frame**:
Exactly what the Telemetry Overlay shows at one moment of a ride, worked out on the Ride Hub and sent to the TV Companion on every second of the ride clock, and at once when the ride pauses or resumes or a Signal Lost changes, so the TV never disagrees with the Ride Screen.
_Avoid_: tick, update, telemetry packet

**Watts Guide**:
The chart on the Telemetry Overlay that shows the watt bands of the Workout's steps moving towards the rider, with the last 30 seconds ridden and the next 2 minutes to come.
_Avoid_: map, mini profile, step profile (the whole Workout's shape on the Ride Hub)

**Ride Screen**:
The Ride Hub's landscape screen during every ride, whether or not the Telemetry Overlay is showing: large controls (overlay side and visibility, pause, skip video, end) with the live numbers kept to one compact row, since the rider watches the TV.
_Avoid_: dashboard, phone overlay

## Video

**Ride Queue**:
The ordered set of YouTube videos chosen before a ride to play on the TV for its duration.
_Avoid_: playlist (except for the YouTube playlist that carries it), lineup

**Fallback Channel**:
A live channel the rider has chosen to end every Ride Queue with, so the TV keeps playing if the chosen videos run out before the ride does.
_Avoid_: backup stream, default channel, filler

**Watch Progress**:
How far into a YouTube video the rider has got, as seen by the app during rides; a video is watched once nearly all of it has played.
_Avoid_: watch history, viewed, seen

## Telemetry

**HR Strap**:
The heart-rate monitor the rider wears, on the chest or the arm, connected directly to the Ride Hub and never to the bike's console.
_Avoid_: HR monitor (when the bike console's HR pairing is meant), sensor

**Sample**:
One second of recorded ride telemetry: the latest watts, cadence, resistance and heart rate, each left empty when no fresh value was received.
_Avoid_: reading, data point, tick

**Signal Lost**:
The state in which the Ride Hub has gone about three seconds without a fresh value from the bike or the HR Strap; the rider is warned at once, and when it is the bike, the ride pauses itself shortly after.
_Avoid_: dropout, disconnect (when a data source is meant), pause (which the rider starts)

**Telemetry Source**:
Where a ride's live telemetry comes from: the bike and HR Strap, a simulated ride, or a replay of a recorded ride.
_Avoid_: mock, feed, provider

**Sandbox**:
The throwaway copy of the rider's history that the app uses whenever a simulated or replayed Telemetry Source is chosen, so nothing done there reaches real history.
_Avoid_: test mode, debug database

## Training

**Ride**:
One recorded session on the bike, either a Free Ride or a Workout, with its Samples, pauses, Ride Queue and summary.
_Avoid_: session, activity, workout (when any ride is meant)

**Pause**:
A stretch of a Ride when the ride clock is stopped and no Samples are written, kept as its start and end; usually the rider starts and ends it from the Ride Screen, and the Ride Hub starts it itself when the bike's Signal Lost has lasted ten seconds.
_Avoid_: break, rest, stop

**Resume**:
Ending a Pause and restarting the ride clock; if the app died during a Ride, it also stores the missing time as a Pause, with no Samples written for that gap, and carries on from the next second.
_Avoid_: continue, unpause

**Discard**:
Throwing a ride away as it ends, before it is kept in history, deleting it with its Samples and pauses; a ride under five minutes ridden (a false start) is offered for discard.
_Avoid_: delete (for a ride already in history), cancel

**Free Ride**:
A ride with no targets: telemetry is recorded and shown, and it counts toward the rider's ride history, but it is never evidence for changing Steady Watts.
_Avoid_: just ride, open ride, manual mode

**Workout**:
A generated ride made of timed steps, each with an intensity target the rider tries to hold; it ends itself at its Planned Length.
_Avoid_: program, session, class

**Planned Length**:
How long a Workout is set to last, chosen before it starts and counted in time ridden, so Pauses don't use it up; the Workout ends itself when it is reached. A Free Ride has none.
_Avoid_: time limit, duration, target time

**Workout Family**:
The kind of Workout: Endurance, Intervals, Hills or Variance.
_Avoid_: workout type, category, zone

**Workout Shape**:
One of the fixed step patterns a Workout Family rotates through, such as Short Intervals or Long Climbs; shapes in a family are meant to be about equally hard.
_Avoid_: template, program, level

**Weekly Plan**:
The rider's week against 2 Endurance and 2 intensity rides, Monday–Sunday, with the intensity rides rotating Intervals → Hills → Variance; worked out from history, never stored.
_Avoid_: schedule, program, training plan

**Start Prompt**:
The card on wizard step 1, and at the top of History, that shows the week's status and one line of advice, and so which family the Weekly Plan suggests.
_Avoid_: banner, suggestion card, prompt card

**Steady Watts**:
The rider's own standing number for the power they can ride steadily, set by the rider, that every step's watt target is scaled from; it changes only when the rider accepts a change.
_Avoid_: Fitness Baseline, FTP, threshold, target watts

**Cadence Band**:
The range of RPM a step asks for; in most steps, the RPM that gives the step's watts at the knob the rider is using, so the two targets always agree.
_Avoid_: RPM window, cadence range, target RPM

**Matched step**:
A step whose Cadence Band follows the rider's knob: every step of Intervals and Variance Workouts, and every step of Hills Workouts except climbs.
_Avoid_: adaptive step, dynamic step

**Endurance HR band**:
The range of heart rates the rider aims to stay in on an Endurance ride, set by the rider; each ride keeps the band it was ridden to.
_Avoid_: HR zone, target zone, Zone 2

**Watts at Target HR**:
The average power a rider holds while their heart rate sits in their Endurance HR band, recorded per Endurance ride as its measure of progress and the evidence for changing Steady Watts.
_Avoid_: efficiency, aerobic score, power-to-HR
