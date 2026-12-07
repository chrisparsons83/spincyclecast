# Video plays in YouTube's own TV app on an Onn Google TV device, with our telemetry overlaid on top

The rider strongly preferred the existing Chromecast (2nd gen), but no ads is a hard requirement, and every route that plays YouTube through our own code (a custom Cast receiver, or an Android TV app embedding the IFrame player) plays signed-out and so shows ads that cannot be skipped from the bike. So the bike TV gets a ~$50–60 Onn Google TV device: the Ride Hub saves the Ride Queue as a private YouTube playlist and asks the TV Companion to open it in YouTube's own TV app (Premium, no ads), and the TV Companion draws a toggleable Telemetry Overlay on top using the system overlay permission. What the rider wanted from "Chromecast" was video on the TV with phone control, and this keeps that.

## Considered Options

- **Custom Cast receiver on the 2nd-gen Chromecast:** free and keeps the dongle, with a clean sidebar beside the video, but Premium likely doesn't apply (ads) and the slowest supported puck is unproven for this workload.
- **Own Android TV app embedding the IFrame player:** full queue control and a sidebar that follows YouTube's rules, but Google blocks sign-in in WebViews, so no Premium.
- **Picture-in-picture tile over YouTube's TV app:** Premium works, but the tile is a small corner window the system positions, not an overlay we can lay out.
- **YouTube's own receiver on the Chromecast, telemetry on the phone only:** free, Premium, but the rider wants eyes on the TV. Kept as the degraded mode, since the Ride Screen always exists.

## Consequences

- The overlay covers part of the video and sits outside YouTube's rules. Accepted for a single-rider, unpublished app; if it breaks, rides continue on the Ride Screen.
- Our app has little control over playback: it opens a playlist, then can only read and drive YouTube's media session. Accepted because videos never sync to workout intensity, and skipping is low priority.
- Amended 2026-12-06 (issue #47): the TV Companion reads and drives that media session through a notification listener, allowed with a second one-time adb grant (`cmd notification allow_listener`). The session carries title, channel, position and length but no video ID, so Watch Progress is matched by title and channel; it takes play, pause and skip-to-next, which is all the control we have.
- Building the Ride Queue needs YouTube write permission (playlist creation).
- The stack must include a second, small Android TV app, and the overlay permission may need a one-time adb grant.
- Confirmed on the rider's onn. 4K Plus (Android TV 14, 2 GB RAM, 32-bit ARM) on 2026-12-03: Premium plays with no ads; a playlist URL opened from our app's background service starts the first video and plays in order; the overlay ticks at 1 Hz with no late ticks, survives video changes and toggles cleanly; the overlay permission is granted with one adb `appops` command. See [Test the YouTube-app-plus-overlay route on the existing Onn device](https://github.com/chrisparsons83/spincyclecast/issues/15).
- The overlay permission is also what lets the TV Companion open YouTube from the background (Android blocks background activity starts otherwise), and the TV Companion runs as a foreground service (`specialUse` type on Android 14).
