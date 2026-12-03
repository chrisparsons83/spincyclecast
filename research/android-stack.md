# Android tech stack: BLE, stay-awake, TV control

Research for [#6](https://github.com/chrisparsons83/spincyclecast/issues/6) (map: #1). Researched 2026-12-02.

**Question.** For an Android-only, single-user, sideloaded app that connects to an FTMS/CPS bike and a BLE HR strap at the same time, keeps the screen on for 60–90 min, saves per-second samples locally, and controls the TV (Cast sender SDK and/or custom LAN messaging to an Android TV app): how do native Kotlin, Flutter, React Native and a Chrome PWA (Web Bluetooth + Cast Web Sender) compare?

## Answer

**Native Kotlin is the best fit. Flutter and React Native both work but need native code for the Cast/foreground-service parts. A Chrome PWA is not advisable as the ride hub.**

All three native-app stacks reach the same Android APIs (BLE GATT, foreground services, `FLAG_KEEP_SCREEN_ON`, Cast Android sender, NSD/sockets). How much glue each needs differs. With Kotlin, every requirement is a first-party API with no plugin layer, and the Cast Android sender's custom-channel API is used directly. Flutter's BLE plugins are mature, but its Cast plugins are thin (custom message channels are not documented in the main plugin), so expect a platform channel in Kotlin. React Native has the most complete cross-platform Cast binding (`react-native-google-cast`), but the stack is Android-only, so cross-platform reach buys nothing here.

The PWA can do the core BLE and Cast calls on Android Chrome. It fails on robustness, though: there is no foreground service, the wake lock is dropped and the page is frozen whenever the tab is hidden, Bluetooth device permissions do not persist (`getDevices()` is still behind a flag), and a web page cannot open raw LAN sockets to an Android TV app.

## Comparison

| Concern | Native Kotlin | Flutter | React Native | Chrome PWA |
|---|---|---|---|---|
| BLE: 2 concurrent GATT connections + notifications | Platform API; Nordic Kotlin-BLE-Library (Beta, coroutines/Flow) optional | `flutter_blue_plus` (per-device queues; free for personal use, commercial licence for for-profit) or `flutter_reactive_ble` ("multiple devices") | `react-native-ble-plx` 3.2.0; Expo dev build only, not Expo Go | Web Bluetooth: connect + notifications supported on Android |
| Reconnect without re-picking device | Yes (store MAC, `connectGatt`) | Yes | Yes | No: `getDevices()` / persistent permissions are flagged (83) on Android |
| Survive screen-off / app switch | `connectedDevice` or `health` foreground service | No built-in support; `flutter_foreground_task` or a custom Kotlin service | `isBackgroundEnabled` option in the library; FGS still needs native/config setup | No foreground service; hidden pages can be frozen |
| Keep screen on 60–90 min | `FLAG_KEEP_SCREEN_ON` / `keepScreenOn`, no permission | Same via plugin (e.g. wakelock) | Same via module | Screen Wake Lock API: released automatically when the tab is hidden; must be re-requested |
| Local per-second storage | Room/SQLite | sqflite/drift | SQLite modules | IndexedDB (works; close it when frozen) |
| Cast sender, custom receiver + custom channel | Cast Android sender (min API 24); `setReceiverApplicationId`, `supportedNamespaces` | `flutter_chrome_cast` 2.0.0: custom app ID yes, custom messaging not documented (only `customData` on load). Plan a Kotlin platform channel | `react-native-google-cast` 4.9.x stable (RN 0.76+, Android 24+); 5.x adds full New Architecture support | Cast Web Sender is supported on Android browsers; custom receivers OK. Session tied to the open page |
| LAN messaging to an Android TV app | NSD (DNS-SD) + sockets/WebSocket | Dart sockets + mDNS plugin | JS/native modules | No raw sockets; HTTPS page to `ws://` LAN host is blocked as mixed content (inference) |
| Sideload | APK via `adb`, no verification needed | Same | Same | No install; needs an HTTPS host |

## Findings

### BLE on Android (all native stacks)

- On Android 12+ the app declares `BLUETOOTH_SCAN` (can set `usesPermissionFlags="neverForLocation"` and drop location) and `BLUETOOTH_CONNECT`. Both are runtime "Nearby devices" permissions. Companion Device Manager is an alternative that needs no location. [Android: Bluetooth permissions](https://developer.android.com/develop/connectivity/bluetooth/bt-permissions)
- **Kotlin:** Nordic's Kotlin-BLE-Library is "now in Beta"; "API should not change". It is coroutine/Flow-based and has a v2 rewrite on `version/2.0`. Optional: the platform `BluetoothGatt` API is enough for two devices. [NordicSemiconductor/Kotlin-BLE-Library](https://github.com/NordicSemiconductor/Kotlin-BLE-Library)
- **Flutter:** `flutter_blue_plus` is actively developed (1,781 commits, 7 open issues). It uses per-device queues so "BLE operations on different devices [can] run at the same time". Licence: free for personal/nonprofit/educational use, "Commercial License" for for-profit use, so it is fine here. On Android background use it says "FlutterBluePlus does not support everything. You may have to fork it" and points to `flutter_foreground_task`. [chipweinberger/flutter_blue_plus](https://github.com/chipweinberger/flutter_blue_plus). `flutter_reactive_ble` (Philips Hue) advertises "Maintaining connection status of multiple BLE devices" but has 140 open issues and no visible recent release. [PhilipsHue/flutter_reactive_ble](https://github.com/PhilipsHue/flutter_reactive_ble)
- **React Native:** `react-native-ble-plx` latest 3.2.0. It "cannot be used in the Expo Go app" (needs a dev build). Option `isBackgroundEnabled`: "Enable background BLE support on Android". New Architecture support is not stated in the README. [dotintent/react-native-ble-plx](https://github.com/dotintent/react-native-ble-plx)

### Staying alive for 60–90 min

- From Android 14, every foreground service must declare a type. The **`connectedDevice`** type covers "interactions with external devices that require a Bluetooth ... connection" and is allowed once `BLUETOOTH_CONNECT`/`SCAN` is granted. The **`health`** type covers "long-running use cases to support apps in the fitness category such as exercise trackers", but it requires `HIGH_SAMPLING_RATE_SENSORS` in the manifest, or a granted body-sensor/Health Connect read permission. Neither type has a time limit (unlike `shortService` at ~3 min, `mediaProcessing` at 6 h/24 h). The Play Console declaration rules do not apply to a sideloaded app. [Android: Foreground service types](https://developer.android.com/develop/background-work/services/fgs/service-types)
- **Recommendation:** run BLE and sample logging in a `connectedDevice` FGS so a screen lock or accidental app switch doesn't drop the ride, and keep the screen on while the ride activity is visible. In Kotlin this is first-party code. In Flutter/RN it means a plugin (`flutter_foreground_task`) or a small native service.
- Keeping the screen on: the window flag `FLAG_KEEP_SCREEN_ON` (or `View.keepScreenOn`) needs no permission and works in all native stacks. (Android docs; the keep-screen-on page URL returned 404 during this research. This is a long-standing platform API.)

### Chrome PWA (Web Bluetooth + Cast Web Sender)

- Web Bluetooth on "Chrome for Android 6.0" supports connect, read/write, GATT notifications and disconnect events. `requestDevice` "must be triggered by a user gesture"; it is secure-context only. [Chrome: Web Bluetooth](https://developer.chrome.com/docs/capabilities/bluetooth)
- Implementation status for Chrome on Android: Start/Stop Notifications supported; **`getDevices()` 83 behind a flag; Persistent Device Permissions 83 behind a flag; `watchAdvertisements()` 85 behind a flag; Advertisement scanning flagged**. In practice the rider has to pick both devices from the chooser each session. [WebBluetoothCG implementation-status](https://github.com/WebBluetoothCG/web-bluetooth/blob/main/implementation-status.md)
- Screen Wake Lock: "previously acquired locks are automatically released when document becomes inactive". It also releases on tab/app switch and must be re-requested on `visibilitychange`. Baseline 2025. [MDN: Screen Wake Lock API](https://developer.mozilla.org/en-US/docs/Web/API/Screen_Wake_Lock_API)
- Hidden pages can be frozen: "JavaScript timers and fetch callbacks don't run". The hidden state is "the likely end to the user's session" on mobile. A ride page that is backgrounded (a notification tap, a phone call) can lose its per-second sampling, and there is no foreground-service escape hatch. [Chrome: Page Lifecycle API](https://developer.chrome.com/docs/web-platform/page-lifecycle-api)
- Cast Web Sender supports "Cast-supported web browsers on Mac, Windows, Linux, ChromeOS, and Android devices" and requires HTTPS. [Cast: Web sender setup](https://developers.google.com/cast/docs/web_sender). Chrome on Android lets sites present via the Cast Web SDK to a Cast receiver app (styled or registered custom receiver). [Chrome blog: Google Cast for Chrome on Android](https://developer.chrome.com/blog/presentation-api) (dated ~2015)
- **Inference (not verified against a spec page this session):** an HTTPS-served PWA cannot open `ws://`/`http://` connections to a LAN Android TV app (mixed-content blocking, plus Chrome's local-network-access restrictions), and the web has no mDNS discovery. That leaves the PWA with Cast only for TV control.

### TV control

- **Cast Android sender:** min API 24 / target 35. `OptionsProvider` → `CastOptions.setReceiverApplicationId(...)`; `supportedNamespaces` for custom `urn:x-cast:` channels. [Cast: Android sender integrate](https://developers.google.com/cast/docs/android_sender/integrate)
- **Flutter:** `flutter_chrome_cast` 2.0.0 (verified publisher, 150 pub points). Supports a custom app ID. Custom messaging is not documented ("Send required values through `customData` in `loadMedia` or `queueLoadItems`"). [pub.dev/flutter_chrome_cast](https://pub.dev/packages/flutter_chrome_cast). Alternatives: `cast` 2.1.0 (raw CASTV2 protocol, supports namespace messages) and `flutter_cast_framework` (alpha). [pub.dev/cast](https://pub.dev/packages/cast), [flutter_cast_framework](https://pub.dev/packages/flutter_cast_framework). For per-second telemetry over a custom channel, a Kotlin platform channel wrapping the official sender is the safer choice.
- **React Native:** `react-native-google-cast` 4.9.x stable (RN 0.76+, Android 24+, New Arch compatibility mode). 5.x is in development with full New Architecture support. Works in custom Expo builds, not Expo Go. [react-native-google-cast](https://github.com/react-native-google-cast/react-native-google-cast). Custom-channel API (`sendMessage` on a namespace) is in its docs site; not re-verified here (the API page 404'd).
- **Android TV app path (any native stack):** NSD implements DNS-SD to register and discover a service on the LAN, then resolve its host/port and open your own socket. [Android: Network service discovery](https://developer.android.com/develop/connectivity/wifi/use-nsd)

### Sideload distribution (2026 status)

- Android developer verification: from **Sept 30, 2026**, enforced only for installs from *participating stores* in Brazil, Indonesia, Singapore and Thailand. It goes global "in 2027", applies to certified devices on Android 8+, and only to mobile/tablet form factors outside Play. [Android developer verification](https://developer.android.com/developer-verification)
- **"Apps installed using ADB won't require verification"**, and the advanced-flow 24-hour wait "does not apply to ADB installs". There is also a free **limited distribution account** ("up to 50 specific devices for testing and personal use at no cost and without ID verification"), and a one-time **advanced flow** for installing unverified APKs. [Verification FAQ](https://developer.android.com/developer-verification/guides/faq)
- Implication: a personal app installed from Android Studio/`adb` is unaffected. If the APK is installed by tapping a file after the 2027 global rollout, register under a free limited-distribution account. The same applies to a side-loaded Android TV receiver app (though enforcement is mobile/tablet only for now). A PWA avoids all of this but needs HTTPS hosting.

## Open points for downstream tickets

- Whether the older Chromecast dongle can run the custom Web Receiver + YouTube is a separate ticket. Every native stack can drive either Cast or an Android TV app, so the stack choice doesn't block that decision.
- Exact FTMS/CPS behaviour of the bike (concurrent connections, notification rate) still needs the nRF Connect probe.
