# TV Companion setup on the Onn

One-time setup to get the TV Companion onto the bike TV's onn. 4K Plus and
drawing the Telemetry Overlay, then a check by hand. Every step after the first
runs from the rider's PC; adb from the Windows Android SDK works straight from
WSL with mirrored networking.

## 1. Wireless adb

- [ ] On the Onn: Settings → System → About → press **Android TV OS build** seven
      times to unlock Developer options.
- [ ] Settings → System → Developer options → turn on **Wireless debugging**.
- [ ] In Wireless debugging, choose **Pair device with pairing code**; note the
      pairing code and the `IP:port` it shows.
- [ ] `adb pair <ip>:<pairing-port>` and type the pairing code.
- [ ] `adb connect <ip>:<port>`, with the port Wireless debugging shows
      outside the pairing dialog (it differs from the pairing port).
- [ ] `adb devices` lists the Onn as `device`.

## 2. Install

- [ ] Download the `apks` artifact from the PR's CI run (or build with
      `./check assembleDebug`) and unzip it.
- [ ] `adb install -r tv-debug.apk` for the TV Companion.
- [ ] `adb install -r hub-debug.apk` on the rider's phone, with the phone
      connected instead (USB or its own wireless debugging).

## 3. Overlay permission

- [ ] `adb shell appops set com.spincyclecast.tv SYSTEM_ALERT_WINDOW allow`
- [ ] YouTube's own TV app is signed in on the Onn with the rider's Premium
      account, the same account the Ride Hub signs in to.
- [ ] `adb shell cmd notification allow_listener com.spincyclecast.tv/com.spincyclecast.tv.MediaSessionListener`
      lets the TV Companion read and drive YouTube's media session (Watch
      Progress, Skip video, pausing the video with the ride).
- [ ] Open **TV Companion** from the Onn's apps row. It starts listening for the
      Ride Hub and shows "Overlay permission: granted" and "Media session
      access: allowed". Opening it once is
      only needed after an install, since it starts by itself at boot.

## 4. Check by hand

- [ ] Phone and Onn on the same Wi-Fi.
- [ ] Start a ride on the phone (a simulated one from debug settings will do).
      The Ride Screen's chip reads "TV: connected" within a few seconds.
- [ ] A strip on the right of the TV shows the Step, Watts, Bike and Body
      cards, and the numbers change every second.
- [ ] Press each arrow on the Ride Screen's overlay pad: the overlay docks to
      that side, as a full-height strip left or right and a full-width band
      top or bottom (the step profile squashed into a thin bar), and the pad
      marks the side the TV reports.
- [ ] Press the pad's centre: the overlay hides and the button reads "Show
      overlay"; press it again and it comes back on the same side.
- [ ] End the ride: the overlay goes away. Start another: it starts on the
      side last docked to.
- [ ] From the couch, ride a Workout and a Free Ride and check every card
      reads at a glance: time left in the step (yellow in its last 10 s), the
      step and its band, the mini profile with its marker, the next step,
      watts coloured under/in/over, knob and cadence with their hints, HR and
      kcal. A Free Ride shows no profile and elapsed time as the big number.
- [ ] Revoke the permission (`adb shell appops set com.spincyclecast.tv
      SYSTEM_ALERT_WINDOW deny`) and start a ride: the Ride Screen says "TV
      needs the overlay permission" and the show/hide button is greyed out.
      Grant it again (step 3) afterwards.
- [ ] Power-cycle the Onn (unplug it), don't open the app, and start another
      ride: the chip still reads "TV: connected" and the strip shows, so the
      TV Companion started at boot.
- [ ] With the Onn off, start a ride: the chip reads "TV: not found" and the ride
      records as normal.

- [ ] Build a Ride Queue of two or three ordinary videos (no live streams) and
      start a ride with it. Within a few seconds a private playlist named like
      "Ride · Dec 3, 6:40 pm" appears in the rider's YouTube library, YouTube's
      TV app opens on it behind the strip, and the chip reads "TV: playing the
      Ride Queue".
- [ ] It plays with no ads (Premium), and each video follows the last in the
      order queued.
- [ ] Start the next ride with a queue: its playlist replaces the last one,
      which is gone from the library.
- [ ] Start a ride with no queue: YouTube isn't opened and no playlist is made.

## 4b. Media session, by hand

- [ ] Ride with a queue of three ordinary videos. Press **Skip video** on the
      Ride Screen: the TV moves on to the next video. The button is greyed
      out while the chip doesn't read "TV: playing the Ride Queue".
- [ ] Pause the ride: the video pauses. Resume: it plays on from where it
      paused.
- [ ] Watch one video to its end and skip another a few minutes in, then end
      the ride. In the builder (feed and the channel's page) the first reads
      "Watched" and the second "Partly watched, … left"; queuing the second
      adds only its time left to the meter.
- [ ] Queue a live stream (or keep the Fallback Channel) and let it play a
      while: it is never marked watched or partly watched afterwards.
- [ ] Ride on the simulated source with a queue and watch part of a video:
      it is marked in the builder while on the simulated source, and not
      after switching debug settings back to Real.
- [ ] `adb logcat -s TvCompanion` mentions the notification listener if its
      access is missing: run the `allow_listener` step again.

If the overlay never shows but the chip reads "TV: connected", run step 3 again:
`adb logcat -s TvCompanion` says when the permission is missing. Without it,
YouTube can't be opened from the background either, and the chip reads "TV
couldn't open the Ride Queue".

## 5. Link resilience, by hand

- [ ] Mid-ride, switch the TV's input away and back, or toggle the Onn's Wi-Fi:
      after about 3 s the overlay dims and says "Phone disconnected, recording
      may have stopped"; after about 60 s it hides. When the link is back the
      overlay returns by itself with the current numbers, and the video was
      never restarted.
- [ ] Start a ride with the TV Companion unreachable, then bring it back:
      the Ride Screen's chip goes from "not found" to "connected" and the
      overlay appears mid-ride.
- [ ] Pull the strap off (or switch the bike off): the TV shows the red Signal
      Lost banner across the top with the same words as the Ride Screen, the
      lost numbers read "--" with a small red mark, and hiding the overlay
      from the pad leaves the banner showing.
- [ ] Pause the ride: the Step card says "Paused". Resume: it goes.
- [ ] End the ride: the overlay and the banner go away.
