# Android TV / Google TV: YouTube playback with a telemetry overlay

Research for issue #4 (part of map #1). Researched 2026-12-02. Prices and support status change, so check them again before buying.

## Question

Can a sideloaded Android TV / Google TV app play YouTube with Premium (no ads) and show a live telemetry sidebar? The sidebar could be the app's own UI, or an overlay on top of the official YouTube app. Which devices fit (Onn 4K Plus, Google TV Streamer, Chromecast with Google TV)? Which architectures work, and how do they compare with a Cast receiver?

## TL;DR

- **Our own app with an IFrame player in a WebView and a native sidebar: technically easy, but Premium most likely does not apply.** Google blocks sign-in inside embedded WebViews. An embed that isn't signed in plays as an anonymous viewer, so monetised videos can show ads. ToS-wise this route is clean, because the sidebar sits *next to* the player, not on top of it.
- **The official YouTube TV app plus our app drawn on top: Premium works, because it is YouTube's own app with the rider signed in.** There are two ways to draw on top:
  - **`SYSTEM_ALERT_WINDOW` overlay.** This can be a full-height strip, and the rider grants it once (in Settings or by adb). It covers part of the full-screen video.
  - **Android 14 TV PiP window in the `health` category.** This is a small corner tile only, but it is the TV multitasking feature Google itself sanctions.
  - Queue control is coarse either way. The app launches a YouTube playlist (built with the Data API, see #5) or single videos by intent. It gets no player events unless it reads YouTube's MediaSession through a notification-listener grant.
- **The Android Player API is dead.** Google fully deprecated it (2023). Don't build on it.
- **Devices:**
  - **Onn 4K Plus (~$30, Android TV 14, 2 GB RAM):** cheapest, and new enough.
  - **Google TV Streamer:** now **$149.99** on the Google Store, over the $50–100 budget. 4 GB RAM.
  - **Chromecast with Google TV:** no longer sold. It received Android 14, but its support status was muddled in 2026.
  - All Google TV devices are also Google Cast targets, so buying one does not close off the Cast-receiver route in #3.
- **Overall confidence: medium.** The platform and ToS facts are high confidence. "Premium does not carry into a WebView embed" and "overlay works smoothly on top of the YouTube TV app" are inferred, not documented. Each needs a 30-minute on-device check before the #10 decision is locked.

## Findings

### 1. YouTube playback options inside a sideloaded TV app

**Android Player API: deprecated, unavailable.** Google's page says: "This SDK has been fully deprecated. It is no longer supported or maintained by" Google, and it points to the IFrame Player API. The revision history (May 2023) says the SDK download was withdrawn. The developers.google.com URLs now return 404, and the notice survives on the developers.google.cn mirror. ([mirror](https://developers.google.cn/youtube/android/player?hl=en), [revision history](https://developers.google.cn/youtube/android/player/revision_history?hl=en)) **Confidence: high.**

**IFrame Player API in a WebView: supported path, with conditions.**
- Playlists can be driven with `loadPlaylist`/`cuePlaylist`, and `onStateChange` reports `ENDED (0)`. That is enough to advance our own queue and know the current video. ([IFrame API reference](https://developers.google.com/youtube/iframe_api_reference))
- Autoplay can be blocked for "unmuted playback without user interaction"; listen for `onAutoplayBlocked`. A D-pad press to start the ride covers this. (same source)
- **Identity requirements:** embedded clients "must provide identification through the `HTTP Referer` request header". In a WebView, set it through `loadDataWithBaseURL`/headers to an HTTPS URL whose domain is the app ID. If it's missing, the player shows **error 153**. ([Required Minimum Functionality](https://developers.google.com/youtube/terms/required-minimum-functionality), [IFrame API errors](https://developers.google.com/youtube/iframe_api_reference))
- YouTube has extended the **Android WebView Media Integrity API** to embeds in Android apps. Apps "automatically send an attested app ID", meaning package name, version and signing certificate, plus a device attestation token from Google Play services. For a sideloaded, self-signed APK this is untested. It may mean reduced functionality rather than a block: RMF says non-compliance "might result in reduced functionality". (same sources; [Android Developers Blog, 2023](https://android-developers.googleblog.com/2023/11/increasing-trust-for-embedded-media.html)) **Confidence: medium. Verify on device.**
- **Layout rules:**
  - "You must not display overlays, frames, or other visual elements in front of any part of a YouTube embedded player."
  - The minimum viewport is 200×200 px, and 480×270 is recommended for 16:9.
  - A **side-by-side** layout (player about 75% width, telemetry sidebar about 25%) complies; a translucent HUD over the video does not. ([RMF](https://developers.google.com/youtube/terms/required-minimum-functionality))
- **Other developer policies:** no background-player features (III.I.9), no blocking or altering ads (III.I.5), no modifying or blocking "any portion or functionality of a YouTube player" (III.I.6). ([Developer Policies](https://developers.google.com/youtube/terms/developer-policies))

**Premium in a WebView embed: most likely not.**
- Premium's ad-free benefit is documented for "all devices and platforms with access to YouTube", incl. smart TVs. The help page **does not mention embeds on third-party sites/apps**. ([Use your YouTube Premium benefits](https://support.google.com/youtube/answer/6308116?hl=en))
- Even if embeds honour a signed-in Premium cookie, the rider can't get signed in inside a WebView:
  - Google blocks OAuth sign-in from embedded Android WebViews (`disallowed_useragent`, enforced since 30 Sep 2021). ([Google Developers Blog](https://developers.googleblog.com/2021/06/upcoming-security-changes-to-googles-oauth-2.0-authorization-endpoint.html))
  - Google's account help lists browsers that "Are embedded in a different application" as ones where sign-in may be stopped. ([Google Account Help](https://support.google.com/accounts/answer/7675428?hl=en))
  - Google TV ships no Chrome, so Custom Tabs, the other OS-sanctioned option in RMF, isn't available.
- Expect anonymous playback, with ads wherever the creator monetises. **Confidence: medium.** The docs are silent on Premium in embeds. The sign-in block is documented, and the outcome is inferred.

**YouTube app intents.**
- Firing `ACTION_VIEW` with a `https://www.youtube.com/watch?v=…` or `…/playlist?list=…` URL hands off to the installed YouTube app (`com.google.android.youtube.tv` on TV). This is standard Android intent resolution. YouTube publishes no documented TV intent API; the old `YouTubeIntents` helper shipped with the deprecated Player API.
- After handoff, our app gets **no playback events**.
- The only generic way to observe it is `MediaSessionManager.getActiveSessions()`, which needs a notification-listener grant. On a TV that grant usually has to be set by adb. **Confidence: medium** (no first-party YouTube doc).

### 2. Drawing telemetry on top of the YouTube app

**`SYSTEM_ALERT_WINDOW` (SAW).**
- SAW lets an app create `TYPE_APPLICATION_OVERLAY` windows "shown on top of all other apps". Apps targeting API 23+ need the user to grant it via `Settings.ACTION_MANAGE_OVERLAY_PERMISSION`. The docs warn: "In some cases, a matching Activity may not exist". TV builds often hide this screen. ([Manifest.permission](https://developer.android.com/reference/android/Manifest.permission#SYSTEM_ALERT_WINDOW), [Settings](https://developer.android.com/reference/android/provider/Settings#ACTION_MANAGE_OVERLAY_PERMISSION))
- The protection level includes `appop|development`, so if the settings screen is missing, a one-time `adb shell appops set <pkg> SYSTEM_ALERT_WINDOW allow` grants it. adb runs over Wi-Fi via wireless debugging. ([adb docs](https://developer.android.com/tools/adb))
- A non-focusable overlay leaves remote input going to YouTube.
- Trade-offs:
  - YouTube stays full-screen, so the strip **covers about 20–25% of the video** (or is semi-transparent).
  - Android guidance says SAW is "reserved for the framework's system-level user interactions". For a sideloaded personal app that's a guideline, not a block.
  - It is not a YouTube API client, so the embed RMF overlay rule doesn't literally apply. It is still modifying the viewing UI, which is a grey area under the general YouTube ToS. Personal use, nothing distributed.
- **Confidence:** high that it works technically, medium on smoothness over the YouTube TV app. Verify on device.

**Picture-in-picture on TV (Android 14+).**
- TV multitasking uses PiP "to allow two separate apps to coexist on the screen: one running in full screen, with a second running in PiP mode". TV devices before Android 14 don't support it.
- Allowed PiP categories are `communication`, `smartHome`, **`health` ("fitness tracking or health monitoring")** and `ticker`. "Any playback of media content" is **not** allowed in PiP on TV.
- So the sanctioned shape is **YouTube full-screen with our telemetry as a `health` PiP tile**, not YouTube in PiP. ([TV multitasking](https://developer.android.com/training/tv/get-started/multitasking))
- Limits:
  - The window is small and placed by the system: a corner tile, not a sidebar.
  - It gets no input focus.
  - The docs say entering PiP "requires explicit and intentional action by the user". That's a Play quality rule, but plan a "start overlay" button.
  - PiP may be disabled on low-RAM devices; check `FEATURE_PICTURE_IN_PICTURE`. This is a real risk on 2 GB boxes. ([PiP guide](https://developer.android.com/training/tv/playback/picture-in-picture))
- **Confidence: medium-high** (documented). Behaviour on Onn hardware is unverified.

### 3. Devices

| | Onn 4K Plus | Google TV Streamer | Chromecast with Google TV (4K/HD) |
|---|---|---|---|
| Price / availability (2026-12-02) | ~$29.88, Walmart US only ([9to5Google](https://9to5google.com/2025/05/19/walmart-onn-4k-plus-google-tv-now-available/); Walmart blocks bots, so not verified live) | **$149.99** on Google Store ([store spec page](https://store.google.com/us/product/google_tv_streamer_specs?hl=en-US)); launched at $99.99 | Discontinued, no longer sold on Google Store ([Android Central](https://www.androidcentral.com/streaming-tv/the-chromecast-with-google-tv-is-officially-no-longer-available-for-purchase)); used market only |
| OS | Android TV 14 ([AFTVnews](https://www.aftvnews.com/?p=44911), [Android Authority review](https://www.androidauthority.com/onn-4k-plus-2025-review-3563250/)) | Android TV OS (14 at launch) | Updated Android 12 → 14 from Mar 2025 ([Notebookcheck](https://www.notebookcheck.net/Chromecast-with-Google-TV-gets-Android-14-but-you-may-want-to-hold-on-before-updating.978379.0.html)) |
| RAM / storage | 2 GB / 16 GB, Wi-Fi 6 (Walmart listing via search) | 4 GB / 32 GB, gigabit Ethernet, HDMI 2.1 (store spec) | 2 GB / 8 GB (Google spec, from memory, medium) |
| TV PiP (needs Android 14) | Yes in principle; low-RAM may disable it | Yes | Yes after update |
| Sideloading | Standard Android TV: Developer options, "Install unknown apps" per source, or adb over Wi-Fi | Same | Same |
| Cast target | Google TV devices ship the "Chromecast built-in"/Google Cast system app ([Google TV help](https://support.google.com/googletv/answer/10049912)) | Listed as a cast target alongside Chromecast ([Cast help](https://support.google.com/googlecast/answer/3006709?hl=en)) | Yes |
| Support outlook | New (2025) | Current flagship | In May 2026 a support page briefly listed it as deprecated, and Google then said that was an error ([9to5Google](https://9to5google.com/2026/05/22/google-chromecast-updates-ended/)) |

- **Performance:** a WebView IFrame player plus a light native sidebar is modest work. YouTube's own TV app on 2 GB boxes is the normal use case.
- An extra SAW overlay or PiP window adds memory pressure, so the Streamer's 4 GB gives the most headroom.
- Android TV 14 on the Onn 4K Plus had early app-compatibility complaints (AFTVnews).

### 4. Architectures and trade-offs vs. a Cast receiver

| Architecture | Premium / no ads | Sidebar | Queue control | ToS posture | Fragility |
|---|---|---|---|---|---|
| **A. Own TV app: WebView IFrame player + native sidebar** (phone sends telemetry over LAN) | Unlikely, because WebView sign-in is blocked | Full, side-by-side, compliant | Full: our queue, `ENDED` events, skip | Clean if Referer is set and nothing overlays the player | Referer/Media Integrity on a sideloaded APK; embed-disabled videos (error 101/150) |
| **B. YouTube TV app + SAW overlay strip** | Yes, native app signed in | Full-height strip over the video | Coarse: launch a playlist URL; events only via MediaSession plus a notification-listener grant | Grey area (UI overlay on YouTube's app); personal use | Overlay grant may need adb; YouTube app updates; covers part of the video |
| **C. YouTube TV app + `health` PiP tile** (Android 14+) | Yes | Small corner tile only | Same as B | Uses the sanctioned TV multitasking category | System places the tile; may be off on low-RAM boxes |
| **D. Cast receiver (#3), on the old dongle or on any Google TV device** | Same question as A: an IFrame embed in a receiver page has no signed-in YouTube session | Full HTML sidebar | Full | Same as A | Receiver registration fee/dev console; older-dongle performance |

- **The key trade-off is Premium versus control.** Architectures that keep Premium (B, C) hand playback to the YouTube app and give up fine queue control and events. Those with full control and a compliant sidebar (A, D) most likely lose Premium.
- Compared with a Cast receiver, an Android TV app adds B and C, which are the **only routes that reliably honour Premium while showing live telemetry**. It costs about $30 (Onn) to $150 (Streamer) and means sideloading.
- A Google TV box can also run D, so buying one keeps both doors open.

## Open questions to verify on device before #10

1. Does an IFrame embed in a sideloaded WebView play at all, with the Referer set and no Play-signed attestation? Does it show ads?
2. On the Onn 4K Plus or the Streamer, is "Display over other apps" exposed in Settings, or is adb needed? Does YouTube keep playing smoothly with a SAW strip on top?
3. Is `FEATURE_PICTURE_IN_PICTURE` present on the Onn 4K Plus (2 GB)?
4. Does launching a `playlist?list=` URL into the YouTube TV app autoplay through the list?
