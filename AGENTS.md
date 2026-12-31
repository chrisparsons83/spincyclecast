# Ride Companion

Navigation for agents working in this repo.

- Check: `./check` runs `spotlessCheck test lint assembleDebug` and
  `scripts/update-devices-test`; it picks the
  JDK and Android SDK and creates the gitignored `local.properties` a fresh
  worktree lacks. `./check spotlessApply` fixes formatting and import order.
  A test that fails on CI only: `scripts/repeat-test <module> <filter>`
  reruns it pinned to one CPU.
  `./check recordRoborazziDebug` re-records the README's screenshots.
  One test class: `./check :hub:testDebugUnitTest --tests '*RideRecorderTest'`.
  `./check` queues behind another worktree's build, which can outlast a
  10-minute command, so run it in the background.
  `scripts/update-devices [--local]` installs on the maintainer's real phone and
  TV, so run it only when asked; `scripts/update-devices-test` tests it on fakes.
- Domain terms: `GLOSSARY.md` — use them exactly.
- Trade-offs: `docs/adr/`.
- Research: one `research/*` branch per topic (device quirks, captured
  packets, API facts); read with `git show research/<topic>:research/<topic>.md`.
  `README.md` links to these branches, so never delete them.
- Product spec: GitHub issue #26, linked from every ticket; it runs to ~46 KB,
  so save it to a file and search it by section (`## Implementation
  Decisions`, `## Testing Decisions`, the data model).
- Ride Hub: `hub/src/main/java/com/spincyclecast/hub/ride/` owns the ride
  lifecycle and recording, `workout/` the Workout generator, the Steady Watts
  change log and the Steady Watts advisor, `settings/` the rider's settings,
  `storage/` the Room schema (and `UpgradeCopy`, the file copy made before an
  upgrade), `backup/` the manual backup zip and restore, `telemetry/` the
  Telemetry Sources and the
  bike radio and strap radio (the only doors to the bike and the HR Strap over BLE, read-only, faked in tests),
  `debug/` the Telemetry Source choice and the switch between real history and the Sandbox,
  `youtube/` the YouTube gateway (the only door to the Data API, faked in
  tests) and the rider's sign-in, `queue/` the Ride Queue builder, coverage
  meter, the ride's private YouTube playlist and the Watch Progress tracker, `history/` the History page's and the ride detail's numbers worked out
  from stored rides and the Steady Watts log, and the data and scales of the watts and HR charts that the
  ride summary and ride detail share, `tv/` the link to the TV Companion (NSD discovery, the
  hello, the Overlay Frames and the status behind the TV chip on wizard step 4 and the Ride Screen), and the screens sit
  at the package root (`Thumbnails.kt` there is the image loader and the video
  thumbnail; a screen test that lists videos holds a `FakeThumbnails` rule, so
  no test fetches a picture). Tests mirror the source tree.
- `design` (Android library, Compose; ADR 0006) holds the look both apps
  share: the palette tokens (`Palette`, guarded by `PaletteContrastTest`),
  the card shape, bundled Inter and the Ride Hub type scale, the dark Material
  theme, and the glass card, glow backdrop and buttons (gradient, glass and
  glass icon). Screens take every colour from it. The Ride Hub's
  `RideHubTheme` and the `ScreenHeader` every screen opens with sit in `hub`'s
  `ScreenHeader.kt`, its spacing, scrolling page, section card, load status
  row, primary and link buttons in `ScreenPieces.kt`; checks by hand on the
  Pixel: `docs/ride-hub-checks.md`.
- `shared` holds the messages and both ends of the link (`link/`: the Ktor
  server the TV Companion runs and the client the Ride Hub connects with), so
  either app's tests run the other end for real.
- TV Companion (`tv`): `TvCompanion` turns the link's messages into what the
  Telemetry Overlay shows and opens each ride's playlist through
  `YouTubePlayer` (YouTube's TV app and its media session, the only door to
  it, faked in tests), reporting what plays and passing on skip and pause; `CompanionService` is the boot-started foreground
  service that runs it, advertises it over NSD and draws the overlay window.
  Setup: `docs/setup.md`; checks by hand on the Onn: `docs/tv-companion-checks.md`.
- Review rules that are easy to miss: `CODING_STANDARDS.md`.
