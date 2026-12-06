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
- [ ] Open **TV Companion** from the Onn's apps row. It starts listening for the
      Ride Hub and shows "Overlay permission: granted". Opening it once is
      only needed after an install, since it starts by itself at boot.

## 4. Check by hand

- [ ] Phone and Onn on the same Wi-Fi.
- [ ] Start a ride on the phone (a simulated one from debug settings will do).
      The Ride Screen's chip reads "TV: connected" within a few seconds.
- [ ] A strip on the right of the TV shows live watts and changes every second.
- [ ] End the ride: the strip goes away.
- [ ] Power-cycle the Onn (unplug it), don't open the app, and start another
      ride: the chip still reads "TV: connected" and the strip shows, so the
      TV Companion started at boot.
- [ ] With the Onn off, start a ride: the chip reads "TV: not found" and the ride
      records as normal.

If the strip never shows but the chip reads "TV: connected", run step 3 again:
`adb logcat -s TvCompanion` says when the permission is missing.
