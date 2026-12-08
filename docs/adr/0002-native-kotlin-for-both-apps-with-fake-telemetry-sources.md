# Native Kotlin for both apps, in one repo, with simulated and replayed telemetry for agent-driven builds

The Ride Hub (Pixel 9) and the TV Companion (Onn Google TV) are both native Kotlin, in one Gradle project with `hub`, `tv` and a `shared` module holding the messages they exchange. It's Android-only, so a cross-platform stack buys nothing: every hard requirement (two concurrent BLE connections, a `connectedDevice` foreground service, keep-screen-on, Room, NSD, the overlay window) is a first-party API, and Flutter or React Native would need Kotlin bridges for them anyway. The rider doesn't do Android development and the app will be built entirely by coding agents, so mainstream, well-documented Android choices matter more than familiarity.

Agents can't pedal the bike, so live telemetry sits behind a **Telemetry Source** seam with three implementations from day one: the real bike and HR Strap, a simulated ride, and a replay of a recorded ride. Whole rides, through the Ride Screen and the link to the TV Companion, run in an emulator without hardware; the real bike is the final check.

## Considered Options

- **Flutter / React Native:** viable, but the Cast/LAN, foreground-service and BLE pieces end up as Kotlin anyway, so two languages for no gain.
- **Chrome PWA:** no foreground service, wake lock dropped when hidden, no raw LAN to the TV Companion. Ruled out.
- **Test only on the real bike:** simpler, but every change would wait on a human ride.

## Consequences

- Stack: Compose UI; Nordic Kotlin-BLE-Library; Ktor WebSocket server on the TV Companion advertised over NSD, Ride Hub as client, JSON via kotlinx.serialization; Room for rides and Samples, DataStore for settings, manual database-file export, no cloud; Google AuthorizationClient for the `youtube` scope (a Personal mode OAuth client or, if that can't be an Android client, an External one, in production and unverified; never Testing, whose sign-ins expire after 7 days); minSdk 31 for both apps.
- Delivery: GitHub Actions on PRs runs unit tests and lint and builds both APKs as artifacts; installs are manual adb sideloads (wireless adb on the Onn, which also grants the overlay permission). No Play Store or developer account.
- The `shared` module holds both ends of the link as well as its messages: the TV Companion's Ktor WebSocket server and the Ride Hub's Ktor client, plain JVM code with no Android in it. An Android app module can't be a test dependency of the other, so this is what lets each app's tests run the other end for real, as the link is never faked. Each app carries the other's half unused; accepted for two sideloaded APKs.
