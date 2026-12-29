# Ride Companion

A personal companion for riding the BowFlex IC Bike SE. The **Ride Hub** (your
Android phone) reads the bike and the **HR Strap**, runs the **Workout** and
records the ride. The **TV Companion** (on the bike TV's Google TV device)
draws the **Telemetry Overlay** over the video and opens each ride's **Ride
Queue** in YouTube's own TV app. You control everything from the phone's
**Ride Screen**. The terms are defined in [`GLOSSARY.md`](GLOSSARY.md).

Work through this page from the top: it goes from nothing to a first real ride.

## What you need

- A BowFlex IC Bike SE.
- A Bluetooth HR Strap, chest or arm (optional: without it heart rate is left
  empty).
- An Android phone (Android 12 or newer), for the Ride Hub.
- An onn. 4K Plus on the bike TV, for the TV Companion.
- A PC with `adb`. From WSL, the Windows Android SDK's `adb.exe` works with
  mirrored networking: put `networkingMode=mirrored` under `[wsl2]` in
  `%UserProfile%\.wslconfig`, run `wsl --shutdown`, and point `adb` at
  `/mnt/c/Users/<you>/AppData/Local/Android/Sdk/platform-tools/adb.exe`.
- A YouTube Premium account.
- A Google Cloud project (free), made below.

## Google Cloud and YouTube sign-in

The Ride Hub signs in to YouTube through your own Google Cloud project. Google
recognises the app by its package name and the SHA-1 of the key that signed it,
so no client ID or secret goes into the code.

### The signing key

Both apps are signed with one key, kept outside the repo at
`~/.config/spincyclecast/debug.keystore` and, for CI, in the repository secret
`DEBUG_KEYSTORE_BASE64` ([ADR 0005](docs/adr/0005-shared-debug-keystore-kept-outside-the-repo.md)).
**Back that file up** (a password manager will take it). Its SHA-1 is:

```
36:25:EF:19:ED:F9:88:EE:A5:34:C2:37:89:AE:7B:1C:77:78:F0:9D
```

To print it from the file (`keytool` comes with the JDK):

```sh
keytool -list -v -keystore ~/.config/spincyclecast/debug.keystore \
  -storepass android -alias androiddebugkey | grep SHA1
```

On another PC, copy the file to the same path. Only if it is lost, or you are
setting up your own copy of this repo, make a new one, then register *its*
SHA-1 below, put it here, and do
[the one-time switch](#switching-to-the-shared-key-one-time):

```sh
mkdir -p ~/.config/spincyclecast
keytool -genkeypair -keystore ~/.config/spincyclecast/debug.keystore \
  -storetype PKCS12 -storepass android -keypass android -alias androiddebugkey \
  -keyalg RSA -keysize 2048 -validity 10950 -dname "CN=Android Debug,O=Android,C=US"
base64 -w0 ~/.config/spincyclecast/debug.keystore | gh secret set DEBUG_KEYSTORE_BASE64
```

### The project

Do this signed in to the Google account that has YouTube Premium and your
subscriptions.

- [ ] At [console.cloud.google.com](https://console.cloud.google.com), create a
      project.
- [ ] Set its OAuth audience to **Personal** mode, from
      [the Personal mode page](https://console.cloud.google.com/auth/overview/personal).
      **This choice can never be changed**, and only the account that created
      the project can ever sign in to it. In exchange there is no verification,
      no "unverified app" warning and no weekly sign-in.
- [ ] **APIs & Services → Library → YouTube Data API v3 → Enable.**
- [ ] **Google Auth Platform → Clients → Create client**, type **Android**,
      package name `com.spincyclecast.hub`, and the SHA-1 above.

**If Personal mode won't take an Android client**, make a new project (the mode
can't be changed back) and choose **External**; then under **Google Auth
Platform → Audience**, press **Publish app** so it reads **In production**, and
leave it unverified. The cost: signing in shows a "Google hasn't verified this
app" screen, which you pass with **Advanced → Go to … (unsafe)**. Don't leave
it in **Testing**: Testing sign-ins expire after 7 days.

### Check it

Once the Ride Hub is installed (below):

- [ ] Open the Ride Hub and enter your Steady Watts.
- [ ] **Settings → Sign in to YouTube**; it then reads "Signed in".
- [ ] Back, choose **Free Ride → Next → Add or change videos**: your
      subscriptions' recent videos are listed in the Ride Queue builder.

<img src="docs/screenshots/hub/ride-queue.png" width="300" alt="The Ride Queue builder: the coverage meter above the queued videos and the subscriptions feed">

The Ride Hub doesn't show Google's reason when sign-in fails, so go by what
happens:

| What's wrong | What you see | Fix |
|---|---|---|
| Wrong SHA-1, including an APK built without the shared key | "Couldn't open Google sign-in.", or Google's screen closes and Settings still reads "Not signed in" | Compare `apksigner verify --print-certs hub-debug.apk` (in the Android SDK's `build-tools`) with the SHA-1 on the Android client |
| Wrong package name | The same as a wrong SHA-1 | The Android client's package name must be `com.spincyclecast.hub` |
| YouTube Data API v3 not enabled | Sign-in works, but the builder says "Couldn't reach YouTube." | Enable it in the same project, wait a few minutes, press **Retry** |
| Wrong audience | Google's screen refuses the account ("Access blocked"), or sign-in is asked for again after a week | Personal: sign in with the account that created the project. External: **Publish app**, so it is not in Testing |

## Getting the apps

Once the devices are [paired](#wireless-adb), `scripts/update-devices` gets the
apps and [installs them](#install-both-apps) in one go. To get them yourself,
either of these gives you `hub-debug.apk` and `tv-debug.apk`, under
`hub/build/outputs/apk/debug/` and `tv/build/outputs/apk/debug/`.

**From CI:** on GitHub, **Actions → CI**, branch `main`, the latest green run,
download the `apks` artifact and unzip it. Or, in a clone of the repo:

```sh
gh run download -n apks -D apks "$(gh run list --workflow CI --branch main \
  --status success --limit 1 --json databaseId --jq '.[0].databaseId')"
cd apks
```

Artifacts are kept for 90 days.

**Built here:** with a JDK and the Android SDK installed and the signing key in
place, `./check assembleDebug`. Without the key it still builds, with a warning,
but that Ride Hub can't sign in to YouTube.

## TV setup

If either app is already installed from before the shared key, do
[Wireless adb](#wireless-adb) and [Connect the phone](#connect-the-phone), then
[the one-time switch](#switching-to-the-shared-key-one-time), which covers the
rest of this section.

### Wireless adb

- [ ] On the bike TV's Onn: **Settings → System → About**, press **Android TV
      OS build** seven times to unlock Developer options.
- [ ] **Settings → System → Developer options → Wireless debugging**, on.
- [ ] In Wireless debugging, choose **Pair device with pairing code**; note the
      pairing code and the `IP:port` it shows.
- [ ] `adb pair <ip>:<pairing-port>` and type the pairing code.
- [ ] `adb connect <ip>:<port>`, with the port Wireless debugging shows outside
      the pairing dialog (it differs from the pairing port).
- [ ] `adb devices` lists the Onn as `device`.

### Connect the phone

- [ ] On the phone, unlock Developer options (**Settings → About phone**, press
      **Build number** seven times), turn on **USB debugging** or **Wireless
      debugging**, and connect it. `adb devices` now lists both.
- [ ] Note each one's name from `adb devices`. The commands below use them:

```sh
TV=<ip>:<port>
PHONE=<the phone's serial>
```

### Install both apps

`scripts/update-devices` puts the current Ride Hub on the phone and the current
TV Companion on the bike TV's Onn, and opens TV Companion again. It needs a
clone of the repo, the [GitHub CLI](https://cli.github.com) signed in, and a
file naming your two devices by serial, `~/.config/spincyclecast/devices`:

```
phone=<the phone's serial>
bike_tv=<the bike TV Onn's serial>
```

`adb -s "$PHONE" shell getprop ro.serialno` prints a serial (`"$TV"` for the
Onn). Then, from the repo:

```sh
scripts/update-devices           # main's latest green CI build
scripts/update-devices --local   # this checkout, built here
```

It finds each device by its serial, so changed addresses don't matter; only a
lapsed pairing needs you, and it prints the steps. Under WSL it uses the Windows
SDK's `adb.exe`; set `ADB` to use another. It ends with a line per device, such
as `Phone: 0.1.149 → 0.1.151`. It installs nothing while a ride is in progress,
never uninstalls, and with `--local` keeps a Ride Hub that raises the database
schema off the phone. If it can't reach the phone it can't tell whether a ride is
on, so it warns you and still updates the Onn.

The version is at the bottom of the Ride Hub's **Settings** and in the title of
TV Companion. Its last number counts the commits of `main` the build came from;
a build off `main` adds its commit, and `-dirty` for uncommitted changes.

**By hand,** if the script won't do:

```sh
adb -s "$TV" install -r tv/build/outputs/apk/debug/tv-debug.apk
adb -s "$PHONE" install -r hub/build/outputs/apk/debug/hub-debug.apk
```

### Permissions and YouTube on the TV

- [ ] Let the TV Companion draw over other apps:

```sh
adb -s "$TV" shell appops set com.spincyclecast.tv SYSTEM_ALERT_WINDOW allow
```

- [ ] Let it read and drive YouTube's media session (Watch Progress, Skip
      video, pausing the video with the ride):

```sh
adb -s "$TV" shell cmd notification allow_listener com.spincyclecast.tv/com.spincyclecast.tv.MediaSessionListener
```

- [ ] Sign in to YouTube's own TV app on the Onn with your Premium account, the
      same account the Ride Hub signs in to.
- [ ] Open **TV Companion** from the Onn's apps row. It shows "Overlay
      permission: granted" and "Media session access: allowed". Opening it once
      is only needed after an install, since it starts by itself at boot.

## Check the TV

- [ ] Phone and Onn on the same Wi-Fi.
- [ ] On the phone, sign in to YouTube ([Check it](#check-it) above), then at
      the bottom of the first screen open **Debug settings** and choose
      **Simulated ride**.
- [ ] Choose **Free Ride → Next → Add or change videos**, add two ordinary
      videos (no live streams), **Done**. Before you start, the TV chip on
      this last step reads "TV: connected"; then **Start ride**.
- [ ] The Ride Screen's chip reads "TV: connected", then "TV: playing the Ride
      Queue".
- [ ] A strip on the right of the TV shows the numbers, changing every second.
- [ ] YouTube's TV app opens on your two videos and plays them with no ads.
- [ ] The Ride Screen's first chip reads "Simulated": these numbers are a
      script, not your bike.
- [ ] End the ride.
- [ ] Switch back to **Debug settings → Real bike and HR Strap** (or press
      **Use the real bike** on the first screen's warning card).

The Ride Screen during a Workout, and the strip it puts on the TV:

<img src="docs/screenshots/hub/ride-screen.png" width="600" alt="The Ride Screen mid-Workout, with the TV chip reading TV: connected">

<img src="docs/screenshots/tv/overlay-strip.png" width="600" alt="The Telemetry Overlay as a strip on the right of the TV during a Workout">

_Photo of the bike TV mid-ride goes here._
<!-- Add the photo as docs/screenshots/bike-tv.jpg and replace the line above with:
<img src="docs/screenshots/bike-tv.jpg" width="600" alt="The bike TV mid-ride">
-->

The overlay pad's arrows move the overlay to another side; at the top or bottom
it is a band:

<img src="docs/screenshots/tv/overlay-band.png" width="600" alt="The Telemetry Overlay as a band along the bottom of the TV">

Anything amiss, and everything else the TV should do, is in the
[checks by hand](docs/tv-companion-checks.md).

## Switching to the shared key (one time)

Skip this on a device that has never had the app. Apps installed before the
shared key were signed with another one, so Android refuses to install over
them: each has to be uninstalled once, **and uninstalling the Ride Hub deletes
its history**.

- [ ] On the phone: **Settings → Export backup**, saving the zip to Downloads.
- [ ] Copy it off the phone, and check the copy is there:

```sh
adb -s "$PHONE" pull /sdcard/Download/ride-companion-backup-<date>.zip .
```

- [ ] Uninstall both:

```sh
adb -s "$PHONE" uninstall com.spincyclecast.hub
adb -s "$TV" uninstall com.spincyclecast.tv
```

- [ ] [Install the new APKs](#install-both-apps).
- [ ] Open the Ride Hub. It asks for Steady Watts before anything else: enter
      any number (the restore replaces it), then **Settings → Restore backup →
      Choose backup**.
- [ ] Redo [the two adb grants and open TV Companion](#permissions-and-youtube-on-the-tv)
      (uninstalling cleared them).
- [ ] On the phone, sign in to YouTube again. Then press **Allow Bluetooth**
      on the first screen.

## First ride

Start with a dry run, no bike needed:

- [ ] At the bottom of the first screen open **Debug settings** and choose
      **Simulated ride**. A simulated ride uses the **Sandbox**, a throwaway
      copy of your history, so nothing reaches real history.
- [ ] Ride a Workout for a few minutes, then end it.
- [ ] Switch back to **Debug settings → Real bike and HR Strap**; it reads
      "Using real history".

Then set up the Ride Hub for real:

- [ ] Set your **Steady Watts**: the power you can ride steadily for an hour of
      Endurance. Every Workout target is scaled from it. If you typed a rough
      number earlier, change it in **Settings**.
- [ ] Press **Allow Bluetooth** on the first screen and allow Nearby devices.
      The notification permission is asked for when you first start a ride.
- [ ] **Settings → Sign in to YouTube**, if it doesn't already read "Signed in".
- [ ] **Settings → Endurance HR band**: set its low and high.
- [ ] **Settings → Fallback Channel**: choose a channel that is usually live, so
      the TV keeps playing if your videos run out.

For the real ride:

- [ ] Pedal to wake the bike, put on the HR Strap and check it's on.
- [ ] On the bike's console, turn off **Auto Connect HR**, then confirm it on
      the Ride Hub's "Set up your bike" card. The HR Strap connects to the
      phone, never the console.
- [ ] Choose a ride. The first screen suggests one from your week:

<img src="docs/screenshots/hub/wizard.png" width="300" alt="Wizard step 1: the Start Prompt above Free Ride and the Workout Families">

- [ ] Build the Ride Queue, press **Start ride** and get on.

If the bike's or HR Strap's signal is lost mid-ride (Signal Lost), the phone
and the TV both say so, and a lost bike pauses the ride:

<img src="docs/screenshots/tv/signal-lost.png" width="600" alt="The Signal Lost banner along the top of the TV, beside the overlay strip">

When you end the ride you get its summary, and History (the 📈 on the first
screen) keeps the weeks:

<img src="docs/screenshots/hub/summary.png" width="300" alt="The summary after an Endurance ride"> <img src="docs/screenshots/hub/history.png" width="300" alt="History: this week, rides per week and fitness">

## For developers

Start at [`AGENTS.md`](AGENTS.md). `./check` runs what CI runs, and the
trade-offs are in [`docs/adr/`](docs/adr).

The screenshots above are drawn from fixed sample data by each app's
`ScreenshotTest`. Re-record them after changing a screen with:

```sh
./check recordRoborazziDebug
```

Nothing compares them in CI.
