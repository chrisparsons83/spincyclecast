# Ride Hub checks by hand

What to check on the Pixel 9 (Android 15+, which draws every app edge to edge)
after a change to the Ride Hub's look or layout. Robolectric can't fake a real
status bar, navigation bar or camera cutout well, so these are checked on the
phone. The TV Companion's checks are in [tv-companion-checks.md](tv-companion-checks.md).

## 1. Launch and theme

- [ ] Put the phone in light mode and launch the Ride Hub cold (swipe it away
      first): no white flash, the first frame is the dark backdrop.
- [ ] Every screen below is dark, with the phone in light mode and again in
      dark mode.
- [ ] The status bar (clock, battery) and the navigation bar stay visible,
      with light icons, and the backdrop runs behind both.

## 2. Header and bars, screen by screen

On each screen: the header's buttons can be tapped first time, nothing sits
under the status bar, and the bottom-most button (scroll to the end) is clear
of the gesture bar.

- [ ] First use: Steady Watts entry (clear the app's data to see it); Save
      clears the gesture bar.
- [ ] Wizard step 1: History and Settings icon buttons tap first time; Debug
      settings clears the gesture bar.
- [ ] Wizard steps 2, 3 and 4: Back taps first time; Next or Start ride
      clears the gesture bar.
- [ ] Ride Queue builder (step 4's "Add or change videos"): Done taps first
      time; open a channel and its Back taps first time; the last video in the
      list clears the gesture bar.
- [ ] Settings: Back; the last item clears the gesture bar.
- [ ] Debug settings: Back.
- [ ] History: Back; the last ride in the list clears the gesture bar.
- [ ] Ride detail (tap a ride in History): Back; Delete ride clears the
      gesture bar.
- [ ] Summary after a ride: Done or Delete clears the gesture bar.

## 3. Ride Screen, landscape

- [ ] Start a ride (a simulated one from debug settings will do; switch back
      to the real source afterwards) and turn the phone with the camera on the
      left: no chip, number or button sits under
      the camera cutout or either bar.
- [ ] Turn the phone the other way, camera on the right: the same.
- [ ] With the bike off (Signal Lost banner showing), the banner clears the
      status bar and cutout too.

## 4. Dialogs

Each dialog's buttons clear the bars and tap first time.

- [ ] End the ride? (End ride on the Ride Screen), in landscape both ways.
- [ ] Discard this ride? (end a ride under 5 minutes).
- [ ] Delete ride? (summary and ride detail).
- [ ] Restore backup? (Settings).
- [ ] Resume your ride? (stop the app mid-ride with `adb shell am force-stop
      com.spincyclecast.hub`, then reopen it).

## 5. Video thumbnails

Sign in to YouTube first. The tests use a fake image loader, so only the phone
shows real pictures arriving.

- [ ] Ride Queue builder: every video in the Feed, a channel's page, a playlist,
      Liked, Search and the Queued section shows its picture, with the length
      (or "Live") readable over it.
- [ ] Wizard step 4: every queued video shows its picture.
- [ ] Fling up and down a long source (a channel's page after a few pages): the
      scrolling stays smooth.
- [ ] Drag a queued video past its neighbour, and swipe one away.
- [ ] With TalkBack on, a source row reads its title and length, and its button
      reads "Add" or "Queued"; the picture is not a separate stop.
- [ ] Turn on airplane mode, swipe the app away and reopen it: rows keep their
      size, with a glass box where a picture never arrived and the length still
      on it. Turn airplane mode off, scroll the rows away and back: the
      pictures arrive.

## 6. A Workout ending itself

The tests use a fake alerter, so only the phone shows the alert being felt and
heard. Ride the shortest Workout on a simulated source, with media and
notification volume up.

- [ ] At 0:00 left the summary shows by itself, and the phone vibrates (three
      pulses, the last one long) and plays a short tone, both unlike the Signal
      Lost warning.
- [ ] Lock the phone a minute before the end: the vibration and tone still come
      as the Workout finishes, and unlocking shows the summary.
- [ ] The same with another app in front.
- [ ] Open End the ride? just before the end and leave it: the dialog goes away
      and the summary shows.
- [ ] End ride on a Workout before its end: no vibration or tone.

## 7. Simulated and replayed rides

- [ ] With the real source chosen, launch cold (swipe the app away first): no
      warning card flashes on the first screen.
- [ ] Choose **Simulated ride** in debug settings: wizard steps 1 and 4 show a
      solid red card saying the bike isn't being read, easy to tell from the
      glass cards around it, and its words and button are readable.
- [ ] Choose **Replay** of a recorded ride: the card says a recorded ride is
      being replayed.
- [ ] Start a ride on each: the first chip reads "Simulated" or "Replay",
      readable in landscape, and stays while paused. With the camera on either
      side, every chip stays on one line.
- [ ] Force-stop the app mid-ride, reopen it and **Resume**: the chip is still
      there.
- [ ] Press **Use the real bike** on the card, from step 4: the card goes, and
      the normal flow takes over from step 1 (Steady Watts entry if real history
      has none, the bike setup card, **Allow Bluetooth**). Swipe the app away and reopen it: it is
      still on the real source.
- [ ] Start a ride on the real source: there is no extra chip.

## 8. HR Strap after a Bluetooth restart

These need the real strap.

- [ ] Turn the phone's Bluetooth off and on, put the strap on, and open only
      the Ride Hub (no other heart-rate app): wizard step 4 shows the HR Strap
      connected.
- [ ] With the strap switched off, step 4 comes to read "Can't find your HR
      Strap. Check it's on and being worn. Still looking…".
- [ ] Switch the strap on: it connects by itself.
