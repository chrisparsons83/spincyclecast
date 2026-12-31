# Ride Companion

Ride Companion turns a BowFlex IC Bike SE and a TV into a ride you run from your
phone. The **Ride Hub** (an Android phone) reads the bike and the **HR Strap**
(the heart-rate monitor you wear), and runs and records your ride: a timed
**Workout**, or a Free Ride with no targets. The **TV Companion** (a small app on
a Google TV device) plays your videos in YouTube's own TV app and draws the
**Telemetry Overlay**, the live ride numbers, on top.

<img src="docs/screenshots/tv/overlay-strip.png" width="600" alt="The TV during a Workout: a video fills the screen, and a strip of tiles on the right shows the time left in the step, the next step, a chart of the steps coming down towards the rider's watts, a cadence gauge, and heart rate with a small chart">

This is a personal project built for one rider, not affiliated with BowFlex or
YouTube. You are free to fork it, but there is no promise of support.

## What a ride looks like

### 1. Choose a ride

Pick a **Free Ride** (no targets) or a Workout from one of four **Workout
Families** (kinds of Workout): Endurance, Intervals, Hills or Variance. The card
at the top, the **Start Prompt**, shows how your week stands and which one to
ride next.

<img src="docs/screenshots/hub/wizard.png" width="300" alt="Choose a ride on the phone: the week's progress, then Free Ride, Endurance, Intervals, Hills (suggested this week) and Variance, each with the shape of its steps">

### 2. Build the Ride Queue

The **Ride Queue** is the list of YouTube videos the TV plays during the ride.
The meter shows whether they last long enough. A **Fallback Channel**, a live
channel you choose in Settings, goes at the end when it is live, so the TV keeps
playing if the videos run out.

<img src="docs/screenshots/hub/ride-queue.png" width="300" alt="The Ride Queue builder: a meter of video time against ride length, the queued videos ending with a live Fallback Channel, and recent videos from your subscriptions to add">

### 3. Ride

The phone turns sideways into the **Ride Screen**: what to do now, one row of
live numbers, and large buttons to move or hide the overlay, pause, skip the
video and end the ride. You watch the TV.

<img src="docs/screenshots/hub/ride-screen.png" width="600" alt="The Ride Screen during an interval: the watt target, its Cadence Band and a cue to spin up, live watts, heart rate, cadence and knob, and buttons for the overlay, pause, skip video and end ride">

### 4. Put the numbers where you want them

The overlay is a strip on the left or right, as in the picture at the top, or a
band along the top or bottom.

Its biggest tile, the **Watts Guide**, shows the watts to aim for over the next
2 minutes moving towards you, and a white line for the last 30 seconds you rode.
Tiles change colour so you notice without reading: faint green on target, solid
blue under it, solid coral over it. The next step's tile turns yellow 10 seconds
before it starts.

<img src="docs/screenshots/tv/overlay-band.png" width="600" alt="The TV with the Telemetry Overlay as a band of five tiles along the bottom of the video. The Watts Guide is solid coral: the rider's line has climbed above the current step's watts">

### 5. If a signal is lost

**Signal Lost** means the Ride Hub has had no fresh value from the bike or the
HR Strap for about three seconds. The phone and the TV both say so, and a lost
bike soon pauses the ride.

<img src="docs/screenshots/tv/signal-lost.png" width="600" alt="The TV with a red banner reading Bike Signal Lost, pausing in 7 seconds, and dashes with a red dot where the watts and cadence were">

### 6. See how it went

The summary charts the ride's watts and heart rate. On an Endurance ride it also
gives **Watts at Target HR**: the average power you held, between minutes 10 and
25, while your heart rate was in your **Endurance HR band** (the range you set
and aim to stay in).

<img src="docs/screenshots/hub/summary.png" width="300" alt="The ride summary: time, work, watts, heart rate and cadence, charts of watts and heart rate over the ride, and time spent in each step's target">

### 7. Keep the weeks

History shows this week's rides, rides per week, and how your fitness is moving.

<img src="docs/screenshots/hub/history.png" width="300" alt="History: the Start Prompt, this week's days ridden, a bar chart of rides per week and a chart of Watts at Target HR against Steady Watts">

## How it works

```mermaid
flowchart LR
    bike["BowFlex IC Bike SE"] -->|"Bluetooth: watts, cadence, resistance"| hub
    strap["HR Strap"] -->|"Bluetooth: heart rate"| hub
    hub["Ride Hub<br/>(Android phone)"] <-->|"Wi-Fi: JSON over a WebSocket"| tv["TV Companion<br/>(Google TV device)"]
    tv <-->|"opens the playlist, plays,<br/>pauses, skips, reads what plays"| youtube["YouTube's TV app"]
    hub <-->|"reads your videos, saves the<br/>Ride Queue as a private playlist"| api["YouTube Data API"]
```

One Gradle project in Kotlin, four modules:

| Module | What is in it |
|---|---|
| [`hub`](hub/src/main/java/com/spincyclecast/hub) | The Ride Hub: screens, ride recording, Workout generator, history (Room), Bluetooth, YouTube |
| [`tv`](tv/src/main/java/com/spincyclecast/tv) | The TV Companion: the overlay window, YouTube's TV app, a service that starts at boot |
| [`shared`](shared/src/main/kotlin/com/spincyclecast/shared) | The messages between them and both ends of the link, in plain JVM code |
| [`design`](design/src/main/java/com/spincyclecast/design) | The look both apps share: colours, type, cards and buttons |

## Building something similar?

The facts that cost the most to learn, and why the app does what it does. The
research linked below was mostly written before the hardware was tried, and it
marks its own guesses. Where it disagrees with this page, this page is newer,
and the code has the last word.

### Reading the bike over Bluetooth

- The bike advertises as **`ICSE`**, and the app finds it by that name. No
  pairing or PIN is needed.
- Watts, cadence and resistance arrive in FTMS (`0x1826`) **Indoor Bike Data**
  (`0x2AD2`) about twice a second, in a 26-byte frame. That doesn't fit the
  default MTU, so ask for a bigger one, and read the frame by its flags.
- The resistance value is the number on the bike's console. The watts closely
  match the console's but haven't been checked against a power meter. Speed and distance
  are fiction (44 km/h at 56 rpm).
- The app is **read-only**: its interface to the bike has no write operation, so
  it can't send anything to the FTMS Control Point. There is nothing to control:
  resistance is a hand knob, and the bike offers no target settings.
- Heart rate comes from the HR Strap directly (`0x180D`). **Turn off the
  console's Auto Connect HR.** When a strap pairs to the console, the bike drops
  the phone and stops offering FTMS until it is power-cycled.
- A strap may have a **random Bluetooth address**. Android assumes a bare
  address is public until a scan says otherwise, so scan for a remembered strap
  before connecting, or it can fail after Bluetooth restarts.

More: [ADR 0004](docs/adr/0004-platform-ble-behind-a-read-only-bike-radio.md),
[what the real bike showed](https://github.com/chrisparsons83/spincyclecast/issues/8),
[BLE research](https://github.com/chrisparsons83/spincyclecast/blob/research/bowflex-ble/research/bowflex-ble.md),
[`AndroidBikeRadio`](hub/src/main/java/com/spincyclecast/hub/telemetry/AndroidBikeRadio.kt),
[`IndoorBikeData`](hub/src/main/java/com/spincyclecast/hub/telemetry/IndoorBikeData.kt),
[`StrapConnection`](hub/src/main/java/com/spincyclecast/hub/telemetry/StrapConnection.kt).

### Playing YouTube with no ads

- Videos play in **YouTube's own TV app**, signed in with Premium, and the TV
  Companion draws an overlay on top. No ads was a hard requirement.
- Rejected: a custom Cast receiver (Premium likely doesn't apply), our own TV
  app embedding YouTube's player (Google blocks sign-in in embedded web views,
  so no Premium), a picture-in-picture tile (a small corner window the system
  places), and numbers on the phone only (the rider wants eyes on the TV).
- The Ride Hub saves the Ride Queue as a **private playlist**, and the TV opens
  its URL. Opening it from the background needs the overlay permission, granted once
  with `adb`.
- Control is YouTube's **media session**, read through a notification listener
  (a second `adb` grant): play, pause and next. It gives title, channel and
  position but **no video ID**, so videos are matched by title and channel.
- The Data API can't read Watch Later. A Google project left in "Testing" asks
  you to sign in again every 7 days.
- **The overlay sits outside YouTube's rules.** That was accepted here because
  this is one rider's sideloaded app, in no store. If it breaks, rides carry on
  with the Ride Screen alone.

More: [ADR 0001](docs/adr/0001-onn-google-tv-with-youtube-app-and-overlay.md),
research on [Android TV](https://github.com/chrisparsons83/spincyclecast/blob/research/android-tv-youtube/research/android-tv-youtube.md),
[Cast](https://github.com/chrisparsons83/spincyclecast/blob/research/cast-receiver-youtube/research/cast-receiver-youtube.md)
and the [Data API](https://github.com/chrisparsons83/spincyclecast/blob/research/youtube-data-api/research/youtube-data-api.md),
the probe apps for the [overlay](https://github.com/chrisparsons83/spincyclecast/tree/research/onn-overlay-probe/probes)
and the [media session](https://github.com/chrisparsons83/spincyclecast/tree/research/onn-media-session-probe/probes),
[`AndroidYouTubePlayer`](tv/src/main/java/com/spincyclecast/tv/AndroidYouTubePlayer.kt),
[`RidePlaylists`](hub/src/main/java/com/spincyclecast/hub/queue/RidePlaylists.kt).

### Linking the phone and the TV

- The TV Companion runs a WebSocket server and advertises it on the home network
  with **NSD** (DNS-SD). The Ride Hub finds it, so nobody types an address.
  There is no authentication: it trusts the home network.
- Messages are **JSON**. Each side first says its protocol version. If they
  differ, the Ride Hub asks you to update the TV Companion and rides without
  it.
- The Ride Hub sends an **Overlay Frame**, exactly what the overlay shows, on each
  second of the ride clock, and at once on a pause, resume or Signal Lost.
- **The TV never disagrees with the phone** because it runs no ride logic. Each
  new connection starts with the whole state of the ride, and a slow link gets
  the newest frame, not a backlog. With no frames the overlay dims, then hides.
- The ride never waits for the TV.

More: [ADR 0002](docs/adr/0002-native-kotlin-for-both-apps-with-fake-telemetry-sources.md),
[Android stack research](https://github.com/chrisparsons83/spincyclecast/blob/research/android-stack/research/android-stack.md),
[`LinkMessages`](shared/src/main/kotlin/com/spincyclecast/shared/LinkMessages.kt),
[both ends of the link](shared/src/main/kotlin/com/spincyclecast/shared/link),
[`TvLink`](hub/src/main/java/com/spincyclecast/hub/tv/TvLink.kt),
[`TvCompanion`](tv/src/main/java/com/spincyclecast/tv/TvCompanion.kt).

### Workouts on a bike the app can't control

- The app can't change the resistance, so it **cues** you: a watt target and
  the cadence to ride it at.
- Every target is a range of percentages of your **Steady Watts**, the power you
  can hold steadily. You set it yourself. The app never changes it on its own:
  it suggests a new number, from your Watts at Target HR over recent Endurance
  rides or after two weeks off, and you accept it or not.
- In Intervals and Variance rides, and in Hills apart from the climbs, you set
  the knob once and change effort by cadence alone. The **Cadence Band** is what
  makes the step's watts at your knob, **learned from your own steady riding**,
  and it follows if you turn the knob. With nothing learned at that knob, the
  step shows watts only.
- In Endurance rides and on climbs the Cadence Band is fixed, and the app gives
  the knob number that should get you there, also learned from your own rides.
  Until there is enough data there is none, and it never extrapolates.
- One cue at a time. Where the Cadence Band follows your knob, nothing is cued
  while your watts are on target, and otherwise cadence only if it would bring
  them back. Elsewhere cadence comes first, then the knob, and warm-up and
  cool-down put watts first.
- In the main block of an Endurance ride **heart rate wins** from minute 10.
  When yours reaches the top of your Endurance HR band it asks for about 15 W
  less, and at the bottom about 15 W more, at most every 90 seconds, because
  heart rate lags. From then on, while the HR Strap is reading, it cues no knob
  changes even inside the band, so it never pushes you back up as heart rate
  drifts.

More: research on
[cueing](https://github.com/chrisparsons83/spincyclecast/blob/research/manual-resistance-cueing/research/manual-resistance-cueing.md)
and [training](https://github.com/chrisparsons83/spincyclecast/blob/research/adaptive-training/research/adaptive-training.md)
(not all of it was adopted),
[`WorkoutGenerator`](hub/src/main/java/com/spincyclecast/hub/workout/WorkoutGenerator.kt),
[`CueEngine`](hub/src/main/java/com/spincyclecast/hub/ride/CueEngine.kt),
[`CadenceCurves`](hub/src/main/java/com/spincyclecast/hub/ride/CadenceCurves.kt),
[`KnobHintTable`](hub/src/main/java/com/spincyclecast/hub/ride/KnobHintTable.kt),
[`SteadyWattsAdvisor`](hub/src/main/java/com/spincyclecast/hub/workout/SteadyWattsAdvisor.kt).

### Testing without pedalling

- Coding agents built this and can't pedal, so live numbers come from a
  **Telemetry Source**: the real bike and strap, a simulated ride, or a replay
  of a recorded one.
- Simulated and replayed rides use the **Sandbox**, a throwaway copy of the
  history, so a fake ride never changes what the real rider is offered.
- The bike radio, strap radio, YouTube Data API and YouTube's TV app each sit
  behind a **narrow interface** that tests fake.
- The link is never faked: each app's tests run the other end for real.

More: [ADR 0002](docs/adr/0002-native-kotlin-for-both-apps-with-fake-telemetry-sources.md),
[ADR 0003](docs/adr/0003-sandbox-database-for-simulated-and-replayed-rides.md),
[ADR 0004](docs/adr/0004-platform-ble-behind-a-read-only-bike-radio.md),
[`TelemetrySource`](hub/src/main/java/com/spincyclecast/hub/telemetry/TelemetrySource.kt),
[`BikeRadio`](hub/src/main/java/com/spincyclecast/hub/telemetry/BikeRadio.kt),
[`YouTubeGateway`](hub/src/main/java/com/spincyclecast/hub/youtube/YouTubeGateway.kt),
[`YouTubePlayer`](tv/src/main/java/com/spincyclecast/tv/YouTubePlayer.kt).

## Set it up

You need:

- A BowFlex IC Bike SE, and optionally a Bluetooth HR Strap.
- An Android phone (Android 12 or newer).
- A Google TV device on the bike TV. It is tested on an onn. 4K Plus.
- A YouTube Premium account and a free Google Cloud project.
- A PC with `adb`, to install the apps you build or your fork's CI builds.

Then follow **[docs/setup.md](docs/setup.md)**, from nothing to a first ride.

It is **only tested on the IC Bike SE**. Another bike would need code changes,
because the app looks for the advertised name `ICSE`.

## For developers

Start at [`AGENTS.md`](AGENTS.md). Terms are defined in
[`GLOSSARY.md`](GLOSSARY.md) and the trade-offs are in [`docs/adr/`](docs/adr).
`./check` runs what CI runs.

The pictures on this page are drawn from sample data by each app's
`ScreenshotTest`. Re-record them with:

```sh
./check recordRoborazziDebug
```

Nothing compares them in CI, so **a pull request that changes a pictured screen
should re-record the pictures**, and update this page's words if they no longer
fit.

## Licence

[MIT](LICENSE). The bundled Inter font keeps
[its own licence](design/INTER-LICENSE.txt).
