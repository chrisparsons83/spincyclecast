# Can a custom Chromecast receiver play YouTube with Premium and show a live telemetry sidebar?

Research for issue #3 (map: #1). Researched 2026-12-02 against primary sources. Every claim has a source; anything labelled **Inference** is my reasoning, not something a source states.

## Answer

| Part | Verdict | Confidence |
|---|---|---|
| A custom Cast Web Receiver that embeds the YouTube IFrame Player and plays a queue | **Possible** | High |
| A live HTML/CSS telemetry sidebar *beside* the player, fed from the phone over a custom message channel | **Possible** | High |
| Drawing that sidebar (or any overlay) *on top of* the player | **Forbidden** | High |
| Removing, skipping or blocking ads yourself | **Forbidden** | High |
| Getting Premium's ad-free playback inside the receiver's embedded player | **Fragile, probably not possible.** Expect ads on monetized videos. | Medium |
| Smooth playback plus a live sidebar on an older dongle (Chromecast 1st, 2nd or 3rd gen) | **Fragile.** Probably fine at 720p/1080p30 with a lightweight sidebar. Not verified on a device. | Medium |
| Overlaying telemetry on YouTube's own Cast receiver (YouTube's app on the TV) | **Not possible** | Medium-high |

In short, the architecture works and the ToS allow it, provided the sidebar sits next to the player and never on top of it. What you can't count on is Premium: the receiver is not signed in to YouTube and gives you no way to sign in, so the no-ads expectation from #1 probably won't hold on the custom-receiver route.

## 1. Custom Web Receiver: what it is and what it can show

- A Custom Web Receiver is "an HTML5 app that you host on your own servers", built with the Web Receiver JS API. You need one if your app "wants to display content other than audio/video media" or "has custom business logic". The Styled and Default Media Receivers only play media, and their UI is fixed or limited to CSS restyling. ([Web Receiver overview](https://developers.google.com/cast/docs/web_receiver))
- **Custom message channel.** Namespaces "must begin with `urn:x-cast:`". A receiver listens with `context.addCustomMessageListener(CUSTOM_CHANNEL, handler)`. Point-to-point messages are limited to 64 KB, and `urn:x-cast:com.google.cast.media` is reserved. ([Core features](https://developers.google.com/cast/docs/web_receiver/core_features)) Per-second telemetry (watts, RPM, HR, time) is a few hundred bytes, far below that limit.
- **Idle shutdown.** `CastReceiverOptions.disableIdleTimeout`: "If true, prevents the receiver from being closed when it becomes idle after active playback stops… should be used only for non-media apps." `maxInactivity` (default 10 s) sets the heartbeat for idle *sender connections*. ([CastReceiverOptions](https://developers.google.com/cast/docs/reference/web_receiver/cast.framework.CastReceiverOptions)) **Inference:** YouTube plays inside an iframe, not through CAF's media element, so the framework sees the receiver as a non-media app. Set `disableIdleTimeout: true` and `skipPlayersLoad: true` (which skips loading the MPL and Shaka libraries and saves memory on old dongles).
- **Registration and personal use.** The fee is a one-time $5. Register a "Custom Receiver" app with a URL, and you get an app ID. An unpublished receiver runs only on devices whose serial number is registered in the Developer Console. HTTP works during development, but a *published* app must use HTTPS. ([Registration](https://developers.google.com/cast/docs/registration)) **Inference:** for a single rider with one TV, an unpublished app plus one registered dongle is all you need. You never need to publish, which also avoids the publish-time Design Checklist and UX requirements in the Cast SDK terms (§3.4.9, §5). ([Cast SDK Additional Terms](https://developers.google.com/cast/docs/terms))
- **Cast terms.** §3.4.1 says the receiver "cannot be invoked to launch content for which you are not responsible". §3.4.3 forbids encouraging use "in a way that violates our Terms of Service". §1.1 incorporates the Google APIs ToS by reference. Nothing in these terms bans embedding a third-party player. ([Cast SDK Additional Terms](https://developers.google.com/cast/docs/terms))

## 2. YouTube IFrame Player inside the receiver: rules that apply

The receiver page counts as an "API Client", so the YouTube API Services policies apply even for personal use.

**Allowed / required**
- The viewport must be at least 200x200 px. 16:9 players are recommended to be at least 480x270. If controls are shown, the player must be big enough to show them in full. ([Required Minimum Functionality](https://developers.google.com/youtube/terms/required-minimum-functionality); [IFrame API reference](https://developers.google.com/youtube/iframe_api_reference)) On a 1280x720 receiver plane, a player of roughly 960x540 next to a 320 px sidebar meets this comfortably.
- Queueing: `loadPlaylist`, `cuePlaylist` and `loadVideoById` are supported. Queueing search results is deprecated (unsupported since 15 Nov 2020). ([IFrame API reference](https://developers.google.com/youtube/iframe_api_reference)) **Inference:** the phone should build the queue as a list of video IDs (using the Data API, see the YouTube API ticket) and send it over the custom channel. The receiver then calls `loadPlaylist([ids])` or chains `loadVideoById` from the `onStateChange` ENDED event.
- Autoplay is allowed only once the player is visible ("more than half of the player is visible"). Only one autoplaying YouTube player per screen. ([RMF](https://developers.google.com/youtube/terms/required-minimum-functionality))
- Identification: embeds "must provide identification through the `HTTP Referer` request header" and must not use `noreferrer`. Otherwise "reduced functionality" may follow, and error `153` means the Referer is missing. ([RMF](https://developers.google.com/youtube/terms/required-minimum-functionality); [IFrame API reference](https://developers.google.com/youtube/iframe_api_reference)) **Inference:** a receiver served over HTTPS from a real domain sends a Referer normally. Set the `origin` player parameter too.
- Some videos refuse embedding (errors `101`/`150`). The receiver must skip them and tell the phone. ([IFrame API reference](https://developers.google.com/youtube/iframe_api_reference))

**Forbidden**
- "You must not display overlays, frames, or other visual elements in front of any part of a YouTube embedded player" or obscure its controls. ([RMF](https://developers.google.com/youtube/terms/required-minimum-functionality)) This means the sidebar **must sit beside the player, not on top of it.** A translucent HUD over the video breaks the policy.
- You must not "modify, interfere with, replace, or block advertisements placed or served by YouTube" (III.I.5), or "modify, build upon, or block any portion or functionality of a YouTube player" (III.I.6), or "separate, isolate, or modify the audio or video components" (III.I.7). Background-player playback is also banned (III.I.9). ([Developer Policies](https://developers.google.com/youtube/terms/developer-policies)) This rules out ad blocking, extracting stream URLs to play in CAF's own `<video>` or the Default/Styled receiver, and audio-only tricks.
- "You must not make changes to the YouTube player that are not explicitly described by the API documentation." ([RMF](https://developers.google.com/youtube/terms/required-minimum-functionality))

**Existence proof.** The open-source `android-youtube-player` library includes a `chromecast-sender` module and a matching custom receiver that runs the IFrame Player on a Chromecast, controlled from an Android sender. The README says: "This library requires a custom receiver"; "stable. You can use it in your apps." ([PierfrancescoSoffritti/android-youtube-player](https://github.com/PierfrancescoSoffritti/android-youtube-player)) That shows IFrame-on-receiver works in practice. It does not show that Premium works.

## 3. YouTube Premium (no ads)

- Premium promises ad-free videos "across all devices and platforms with access to YouTube", naming smart TVs, consoles and the mobile apps. The page says nothing about third-party embeds or casting. ([Use your Premium benefits](https://support.google.com/youtube/answer/6308116))
- "If you're not signed in, you may see ads on YouTube videos." For embeds, "make sure you're not blocking YouTube cookies". ([I see ads on YouTube videos](https://support.google.com/youtube/answer/7437519)) So ad-free playback in an embed depends on a signed-in youtube.com cookie being present in the browser that renders the iframe.
- **Inference (medium confidence):** the receiver runs in the Chromecast's own browser runtime. It has no keyboard, no account picker and no documented way to sign in to youtube.com. The YouTube iframe is also a third-party frame inside your receiver's origin. So the embedded player will almost certainly run signed out and may show pre-roll and mid-roll ads on monetized videos. A Data API OAuth token on the phone authorizes API calls, but nothing documents it as giving the embedded player a Premium session. Policy III.I.5 forbids working around the ads yourself.
- Any way of getting a youtube.com session cookie into the receiver would be undocumented and could break at any time, so treat it as unavailable.

## 4. Older Chromecast dongles: performance

- "The Cast device is a low-power device with memory, CPU and GPU limitations, so the Web Receiver application should be as lightweight as possible." ([UX guidelines](https://developers.google.com/cast/docs/ux_guidelines))
- Video decode by generation: 1st and 2nd gen do H.264 HP up to L4.1 (720p60 / 1080p30) and VP8. 3rd gen does H.264 up to L4.2 (1080p60). None of them has VP9 or AV1, which only Ultra and later have. ([Supported media](https://developers.google.com/cast/docs/media))
- The receiver UI plane on Chromecast is 720p ("Chromecast displays the receiver page on a 720p graphics plane"). ([Core features](https://developers.google.com/cast/docs/web_receiver/core_features)) Images are limited to 1280x720. ([Supported media](https://developers.google.com/cast/docs/media))
- **Inference:** YouTube's web player picks codecs based on what the browser reports it can decode, so on these dongles it should fall back to H.264 at 720p/1080p30. That's fine for chess, biathlon and podcasts. To keep the sidebar cheap: update plain text nodes about once a second, avoid continuous CSS animation, blur, shadows, canvas charts and web fonts, and skip the CAF player libraries. Running a full YouTube iframe and a live DOM together is the heaviest part of the design and **has not been measured on a real older dongle**. It needs a short spike on the actual device before the decision is locked.
- **Unverified:** Google has dropped support for some first-generation dongles over time. Find out the TV's exact model and firmware before relying on it.

## 5. Alternatives that keep it "Chromecast"

1. **YouTube's own receiver plus telemetry elsewhere.** Casting from the YouTube app launches YouTube's receiver, which honours Premium. But that receiver is YouTube's code, so you cannot add a sidebar to it. The Cast home screen appears "when Web Receiver apps stop running", which reflects one foreground receiver app at a time. ([Cast Basics](https://developers.google.com/cast/docs/design_checklist/cast-basics)) **Inference (medium-high):** you can't run your telemetry receiver at the same time as YouTube's on one dongle. Telemetry would have to go elsewhere, such as the phone screen or the bike console.
2. **Custom receiver with IFrame Player and side-by-side sidebar (this ticket's design).** It's possible and compliant, but probably shows ads. It's the only Chromecast-only route that puts video and telemetry on one TV screen.
3. **Hybrid.** Play YouTube with Premium on the TV and keep telemetry on the phone mounted on the bike. This dodges every risk above but drops the TV sidebar.
4. **Google TV device (Chromecast with Google TV, Google TV Streamer, Onn 4K).** These still accept Cast Web Receivers, with the same caveats as above, and can run a native Android TV app. Whether a native TV app (for example the IFrame Player in a WebView, which the android-youtube-player README notes Google now recommends) can pick up the device's signed-in YouTube/Premium session is a **separate open question** that this research doesn't answer. It's the main reason to keep the Google TV fallback from #1 on the table.

## What is possible, forbidden and fragile

- **Possible:** a custom receiver (unpublished, one registered dongle, $5) that plays a phone-supplied queue of video IDs in the YouTube IFrame Player at ≥480x270 (in practice about 960x540), with a sidebar beside it updated each second over a `urn:x-cast:` channel.
- **Forbidden:** overlaying anything on the player; blocking or skipping ads; extracting streams to play outside the YouTube player; changing the player beyond the documented API.
- **Fragile:** Premium/no-ads inside the receiver (probably not achievable); performance on an older dongle (not measured); embed-disabled videos (101/150) breaking the queue; YouTube "reduced functionality" if Referer identification fails; the receiver being torn down if idle handling is set up wrong.

## Suggested follow-ups (for the map, not done here)

- A device spike: a minimal receiver with IFrame Player and sidebar on the real dongle. Record its model, frame drops, and whether ads appear.
- Decide whether "Premium/no ads" is a hard requirement. If it is, the Chromecast-only custom-receiver route probably fails it, which pushes towards option 3 or a researched Google TV app.
