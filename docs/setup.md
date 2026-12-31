# Setting up your own copy

This page goes from nothing to a first real ride, so work through it from the
top. What the apps do is in the [README](../README.md), and the terms used here
are defined in [`GLOSSARY.md`](../GLOSSARY.md).

You make your own signing key and your own Google project, and you install
builds signed with your key: built on your PC, or by your own fork's CI. The few
things that apply only to the maintainer are in
[Maintainer's copy](#maintainers-copy).

## What you need

- A BowFlex IC Bike SE. It is the only bike this is tested on.
- A Bluetooth HR Strap (the heart-rate monitor you wear), chest or arm. It is
  optional: without it heart rate is left empty.
- An Android phone (Android 12 or newer). With the app on it, it is the **Ride
  Hub**: the device that reads the bike and runs the ride.
- A Google TV device on the bike TV, for the **TV Companion**, the app that
  draws the ride numbers over the video. It is tested on an onn. 4K Plus.
- A PC with `adb`. From WSL, the Windows Android SDK's `adb.exe` works with
  mirrored networking: put `networkingMode=mirrored` under `[wsl2]` in
  `%UserProfile%\.wslconfig`, run `wsl --shutdown`, and point `adb` at
  `/mnt/c/Users/<you>/AppData/Local/Android/Sdk/platform-tools/adb.exe`.
- A YouTube Premium account.
- A Google Cloud project (free), made below.
- A clone of this repo, or of your own fork of it if you want CI to build for
  you, and the [GitHub CLI](https://cli.github.com) signed in.

## The signing key

Both apps are signed with one key of your own, kept outside the repo at
`~/.config/spincyclecast/debug.keystore`
([ADR 0005](adr/0005-shared-debug-keystore-kept-outside-the-repo.md)).

- [ ] Make it (`keytool` comes with the JDK). On a second PC, don't make another:
      copy the file to the same path.

```sh
mkdir -p ~/.config/spincyclecast
keytool -genkeypair -keystore ~/.config/spincyclecast/debug.keystore \
  -storetype PKCS12 -storepass android -keypass android -alias androiddebugkey \
  -keyalg RSA -keysize 2048 -validity 10950 -dname "CN=Android Debug,O=Android,C=US"
```

- [ ] **Back that file up** (a password manager will take it). The file is the
      secret: its passwords are the standard public ones.
- [ ] Print its SHA-1 and note it. Your Google project needs it below.

```sh
keytool -list -v -keystore ~/.config/spincyclecast/debug.keystore \
  -storepass android -alias androiddebugkey | grep SHA1
```

## Google Cloud and YouTube sign-in

The Ride Hub signs in to YouTube through your own Google Cloud project. Google
recognises the app by its package name and the SHA-1 of the key that signed it,
so no client ID or secret goes into the code.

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
      package name `com.spincyclecast.hub`, and your key's SHA-1.

**If Personal mode won't take an Android client**, make a new project (the mode
can't be changed back) and choose **External**; then under **Google Auth
Platform → Audience**, press **Publish app** so it reads **In production**, and
leave it unverified. The cost: signing in shows a "Google hasn't verified this
app" screen, which you pass with **Advanced → Go to … (unsafe)**. Don't leave
it in **Testing**: Testing sign-ins expire after 7 days.

[Check it](#check-youtube-sign-in) once the Ride Hub is installed.

## Getting the apps

You need `hub-debug.apk` (the Ride Hub's app) and `tv-debug.apk` (the TV Companion),
signed with your key. Once the devices are [paired](#wireless-adb),
`scripts/update-devices` gets them and [installs them](#install-both-apps) in
one go. To get them yourself, build them on your PC or let your fork's CI do it.
Either way they end up under `hub/build/outputs/apk/debug/` and
`tv/build/outputs/apk/debug/`, or, downloaded from CI, in the folder you unzip
them to.

**Built on your PC:** with JDK 21 and the Android SDK installed and your signing
key in place, `./check assembleDebug`. Without the key it still builds, with a
warning, but that Ride Hub can't sign in to YouTube.

**From your fork's CI:**

- [ ] On your fork's **Actions** tab, enable workflows.
- [ ] Give it your key, and tell `gh` that your fork, not the repo it was forked
      from, is the one to use:

```sh
base64 -w0 ~/.config/spincyclecast/debug.keystore |
  gh secret set DEBUG_KEYSTORE_BASE64 --repo <you>/spincyclecast
gh repo set-default <you>/spincyclecast
```

- [ ] CI builds on a push to `main`, so push something there, an empty commit if
      nothing else (`git commit --allow-empty -m "Build with my key"`). A push
      to `main` without the secret fails.
- [ ] Download the latest green run's APKs: **Actions → CI**, branch `main`,
      the `apks` artifact, unzipped. Or:

```sh
gh run download -n apks -D apks "$(gh run list --workflow CI --branch main \
  --status success --limit 1 --json databaseId --jq '.[0].databaseId')"
cd apks
```

Artifacts are kept for 90 days.

## TV setup

If either app is already installed and was signed with another key, do
[Wireless adb](#wireless-adb) and [Connect the phone](#connect-the-phone), then
[If the signing key changes](#if-the-signing-key-changes), which covers the rest
of this section.

### Wireless adb

- [ ] On the bike TV's Google TV device: **Settings → System → About**, press
      **Android TV OS build** seven times to unlock Developer options.
- [ ] **Settings → System → Developer options → Wireless debugging**, on.
- [ ] In Wireless debugging, choose **Pair device with pairing code**; note the
      pairing code and the `IP:port` it shows.
- [ ] `adb pair <ip>:<pairing-port>` and type the pairing code.
- [ ] `adb connect <ip>:<port>`, with the port Wireless debugging shows outside
      the pairing dialog (it differs from the pairing port).
- [ ] `adb devices` lists the TV device as `device`.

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
TV Companion on the bike TV's device, and opens TV Companion again. It needs a
clone of the repo, the GitHub CLI signed in, and a file naming your two devices
by serial, `~/.config/spincyclecast/devices`:

```
phone=<the phone's serial>
bike_tv=<the bike TV device's serial>
```

`adb -s "$PHONE" shell getprop ro.serialno` prints a serial (`"$TV"` for the
TV). Then, from the repo:

```sh
scripts/update-devices --local   # this checkout, built here
scripts/update-devices           # your fork's latest green CI build of main
```

The second needs [your fork's CI](#getting-the-apps) and `gh repo set-default`
pointed at your fork; without that it may fetch builds signed with someone
else's key.

It finds each device by its serial, so changed addresses don't matter; only a
lapsed pairing needs you, and it prints the steps. Under WSL it uses the Windows
SDK's `adb.exe`; set `ADB` to use another. It ends with a line per device, such
as `Phone: 0.1.149 → 0.1.151`. It installs nothing while a ride is in progress,
never uninstalls, and with `--local` keeps a Ride Hub that raises the database
schema off the phone. If it can't reach the phone it can't tell whether a ride is
on, so it warns you and still updates the TV.

The version is at the bottom of the Ride Hub's **Settings** and in the title of
TV Companion. Its last number counts the commits of `main` the build came from;
a build off `main` adds its commit, and `-dirty` for uncommitted changes.

**By hand,** if the script won't do, from the repo (or from the folder of
downloaded APKs, keeping their paths):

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

- [ ] Sign in to YouTube's own TV app on the TV device with your Premium
      account, the same account the Ride Hub signs in to.
- [ ] Open **TV Companion** from the TV's apps row. It shows "Overlay
      permission: granted" and "Media session access: allowed". Opening it once
      is only needed after an install, since it starts by itself at boot.

## Check YouTube sign-in

- [ ] Open the Ride Hub and enter your **Steady Watts**: the power you can ride
      steadily. Workout targets are scaled from it, and a rough number will do
      for now.
- [ ] **Settings → Sign in to YouTube**; it then reads "Signed in".
- [ ] Back, choose **Free Ride → Next → Add or change videos**: your
      subscriptions' recent videos are listed in the Ride Queue builder, where
      you choose the videos for a ride.

The Ride Hub doesn't show Google's reason when sign-in fails, so go by what
happens:

| What's wrong | What you see | Fix |
|---|---|---|
| Wrong SHA-1, including an APK built without your signing key | "Couldn't open Google sign-in.", or Google's screen closes and Settings still reads "Not signed in" | Compare `apksigner verify --print-certs hub-debug.apk` (in the Android SDK's `build-tools`) with the SHA-1 on the Android client |
| Wrong package name | The same as a wrong SHA-1 | The Android client's package name must be `com.spincyclecast.hub` |
| YouTube Data API v3 not enabled | Sign-in works, but the builder says "Couldn't reach YouTube." | Enable it in the same project, wait a few minutes, press **Retry** |
| Wrong audience | Google's screen refuses the account ("Access blocked"), or sign-in is asked for again after a week | Personal: sign in with the account that created the project. External: **Publish app**, so it is not in Testing |

## Check the TV

- [ ] Phone and TV device on the same Wi-Fi.
- [ ] On the phone, sign in to YouTube ([above](#check-youtube-sign-in)), then at
      the bottom of the first screen open **Debug settings** and choose
      **Simulated ride**.
- [ ] Choose **Free Ride → Next → Add or change videos**, add two ordinary
      videos (no live streams), **Done**. Before you start, the TV chip on
      this last step reads "TV: connected"; then **Start ride**.
- [ ] The **Ride Screen** (the phone's screen during a ride) has a chip that
      reads "TV: connected", then "TV: playing the Ride Queue".
- [ ] A strip on the right of the TV (the **Telemetry Overlay**) shows the time
      ridden and the knob, the watts, a cadence gauge, and heart rate with a
      small chart, changing every second. A Workout adds the next step and a
      chart of the watts to aim for.
- [ ] YouTube's TV app opens on your two videos and plays them with no ads.
- [ ] The Ride Screen's first chip reads "Simulated": these numbers are a
      script, not your bike.
- [ ] Press the overlay pad's arrows: the overlay moves to that side; at the top
      or bottom it is a band.
- [ ] End the ride.
- [ ] Switch back to **Debug settings → Real bike and HR Strap** (or press
      **Use the real bike** on the first screen's warning card).

Anything amiss, and everything else the TV should do, is in the
[checks by hand](tv-companion-checks.md).

## First ride

Start with a dry run, no bike needed:

- [ ] At the bottom of the first screen open **Debug settings** and choose
      **Simulated ride**. A simulated ride uses the **Sandbox**, a throwaway
      copy of your history, so nothing reaches real history.
- [ ] Ride a Workout (a ride with timed targets) for a few minutes, then end it.
- [ ] Switch back to **Debug settings → Real bike and HR Strap**; it reads
      "Using real history".

Then set up the Ride Hub for real:

- [ ] Set your **Steady Watts**: the power you can ride steadily for an hour of
      Endurance. Every Workout target is scaled from it. If you typed a rough
      number earlier, change it in **Settings**.
- [ ] Press **Allow Bluetooth** on the first screen and allow Nearby devices.
      The notification permission is asked for when you first start a ride.
- [ ] **Settings → Sign in to YouTube**, if it doesn't already read "Signed in".
- [ ] **Settings → Endurance HR band**: set the low and high of the heart rate
      you aim to hold on an Endurance ride.
- [ ] **Settings → Fallback Channel**: choose a channel that is usually live, so
      the TV keeps playing if your videos run out.

For the real ride:

- [ ] Pedal to wake the bike, put on the HR Strap and check it's on.
- [ ] On the bike's console, turn off **Auto Connect HR**, then confirm it on
      the Ride Hub's "Set up your bike" card. The HR Strap connects to the
      phone, never the console.
- [ ] Choose a ride. The first screen suggests one from your week.
- [ ] Build the Ride Queue, press **Start ride** and get on.

If the bike's or HR Strap's signal is lost mid-ride (Signal Lost), the phone
and the TV both say so, and a lost bike pauses the ride. When you end the ride
you get its summary, and History (the 📈 on the first screen) keeps the weeks.

## If the signing key changes

Android refuses to install an app over one signed with another key, say after
you lose the key and make a new one. Each app has to be uninstalled once, **and
uninstalling the Ride Hub deletes its history**, so back it up first.

- [ ] Add the new key's SHA-1 to the Android client in your Google project (and,
      if your fork's CI builds for you, set the `DEBUG_KEYSTORE_BASE64` secret
      again).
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

## Maintainer's copy

This applies only to the maintainer of this repo.

- The signing key's SHA-1, registered on the Google project's Android client:

```
36:25:EF:19:ED:F9:88:EE:A5:34:C2:37:89:AE:7B:1C:77:78:F0:9D
```

- The key is at `~/.config/spincyclecast/debug.keystore` and, for CI, in this
  repo's secret `DEBUG_KEYSTORE_BASE64`. Keep the backup: a GitHub secret can't
  be read back. Changing the key means registering a new SHA-1 and
  [uninstalling both apps](#if-the-signing-key-changes), so it stays put.
- This repo's CI builds are signed with that key, so `scripts/update-devices`
  (no `--local`) installs them as they are. To fetch them by hand:
  **Actions → CI**, branch `main`, the latest green run, the `apks` artifact, or
  the `gh run download` command under [Getting the apps](#getting-the-apps).
