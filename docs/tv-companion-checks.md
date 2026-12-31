# TV Companion checks by hand

What to check on the bike TV's Onn, beyond setup's
[short TV check](setup.md#check-the-tv). It assumes
[the TV setup](setup.md#tv-setup) is done: both apps installed, the two adb
grants, and YouTube's TV app signed in.

## 1. Overlay and Ride Queue

- [ ] Phone and the bike TV's Onn on the same Wi-Fi.
- [ ] Start a ride on the phone (a simulated one from debug settings will do).
      The Ride Screen's chip reads "TV: connected" within a few seconds.
- [ ] A strip on the right of the TV shows, in a Workout, five tiles: the step,
      the next step, the Watts Guide with the watts now, the cadence gauge and
      the heart rate. The numbers change every second.
- [ ] Watch the overlay's clock for 10 minutes: no second is skipped. Pause
      the ride for over 3 s: the overlay stays undimmed.
- [ ] Press each arrow on the Ride Screen's overlay pad: the overlay docks to
      that side, as a full-height strip left or right and a full-width band
      top or bottom, and the pad marks the side the TV reports. In a strip the
      Watts Guide's steps come down from the top; in a band they come in from
      the right, and the next step's tile sits after it.
- [ ] On the bike TV, with the overlay on each side in turn, and again with
      the Signal Lost banner up (switch the bike off) and then with the overlay
      hidden: every tile and the banner show whole, with a visible gap to the
      edge of the picture. The bike TV zooms in slightly, which crops the
      picture's edge (Overscan).
- [ ] Press the pad's centre: the overlay hides and the button reads "Show
      overlay"; press it again and it comes back on the same side.
- [ ] End the ride: the overlay goes away. Start another: it starts on the
      side last docked to.
- [ ] From the saddle, ride a Workout with the overlay as a strip and then as a
      band, and check every tile reads at a glance: time left in the step, its
      name and number, time left in the ride and the knob ("34 → 38" while it
      needs turning); the next step, its watts and its length; the Watts Guide,
      its watt labels and the watts now; the cadence gauge with the Cadence
      Band's two numbers; heart rate, its chart and the calories.
- [ ] Ride out of range on watts, then on cadence: that number's whole tile fills
      solid blue under the target and coral over it, and is faint green in range.
      Judge whether the solid fill on the Watts Guide is too much.
- [ ] Watch a step change: the next step's tile turns yellow for the last 10
      seconds, and neither the watts nor the cadence tile flashes blue or coral
      in the new step's first 10 seconds.
- [ ] Watch the Watts Guide beside the countdown: it moves once a second, with
      it, and a step's block reaches the now line as the countdown reaches zero.
- [ ] Judge whether the cadence gauge, with its target always in the middle and
      its needle swinging at a step change, reads better than a fixed scale
      would.
- [ ] Ride an Endurance ride: the heart rate chart shows the Endurance HR band
      behind the line, running on past now, and the heart rate tile takes a
      colour too.
- [ ] Ride a Free Ride: no Watts Guide and no next step, time ridden as the big
      number, a small watts tile, a gauge with no green section, and video where
      the rest of the overlay would be.
- [ ] Revoke the permission (`adb shell appops set com.spincyclecast.tv
      SYSTEM_ALERT_WINDOW deny`) and start a ride: the Ride Screen says "TV
      needs the overlay permission" and the show/hide button is greyed out.
      Before that ride, wizard step 4's TV chip already says so.
      Grant it again ([setup](setup.md#permissions-and-youtube-on-the-tv))
      afterwards.
- [ ] Power-cycle the Onn (unplug it), don't open the app, and start another
      ride: the chip still reads "TV: connected" and the strip shows, so the
      TV Companion started at boot.
- [ ] With the Onn off, start a ride: the chip reads "TV: not found" and the ride
      records as normal.
- [ ] With the Onn off, open wizard step 4: its TV chip reads "TV: not found".
      Switch the Onn on and wait for it to boot: the chip turns to "TV:
      connected" without leaving the step, and the TV shows nothing.

- [ ] Build a Ride Queue of two or three ordinary videos (no live streams) and
      start a ride with it. Within a few seconds a private playlist named like
      "Ride · Dec 3, 6:40 pm" appears in the rider's YouTube library, YouTube's
      TV app opens on it behind the strip, and the chip reads "TV: playing the
      Ride Queue".
- [ ] It plays with no ads (Premium), and each video follows the last in the
      order queued.
- [ ] Start a ride with a Ride Queue of one video: it plays on the TV within
      about 30 seconds. If it doesn't, the Ride Screen says why beside **Try
      again**, and `adb logcat -s YouTube` on the phone shows each call that
      failed with its status and reason.
- [ ] Start the next ride with a queue: its playlist replaces the last one,
      which is gone from the library.
- [ ] Start a ride with no queue: YouTube isn't opened and no playlist is made.

## 2. Media session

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
      access is missing: [grant it again](setup.md#permissions-and-youtube-on-the-tv).

If the overlay never shows but the chip reads "TV: connected",
[grant the overlay permission again](setup.md#permissions-and-youtube-on-the-tv):
`adb logcat -s TvCompanion` says when it is missing. Without it,
YouTube can't be opened from the background either, and the chip reads "TV
couldn't open the Ride Queue".

## 3. Link resilience

- [ ] Mid-ride, switch the TV's input away and back, or toggle the Onn's Wi-Fi:
      after about 3 s the overlay dims and says "Phone disconnected, recording
      may have stopped"; after about 60 s it hides. When the link is back the
      overlay returns by itself with the current numbers, and the video was
      never restarted.
- [ ] Start a ride with the TV Companion unreachable, then bring it back:
      the Ride Screen's chip goes from "not found" to "connected" and the
      overlay appears mid-ride.
- [ ] Pull the strap off (or switch the bike off): the TV shows the red Signal
      Lost banner along the top with the same words as the Ride Screen, the
      lost numbers read "--" with a small red mark, their tiles go plain, their
      line has a gap for the seconds lost, and hiding the overlay
      from the pad leaves the banner showing.
- [ ] Pause the ride: the step's tile says "Paused" in place of the time left in
      the ride, and the charts hold still. Resume: it goes, and the lines carry
      on with no gap.
- [ ] With the overlay as a strip, in a Workout that is both paused and in
      Signal Lost (switch the bike off), read it from the saddle: every line
      of every tile reads whole, and the banner doesn't cover the strip.
- [ ] With the banner still up, press each arrow on the overlay pad and then
      its centre: beside a strip the banner takes the rest of the width, it
      sits just below a top band, and it spans the top with the overlay at the
      bottom or hidden.
- [ ] End the ride: the overlay and the banner go away.
