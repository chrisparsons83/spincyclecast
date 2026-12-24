# One dark look for both apps, shared through a `design` module, with faux glass

Both apps are always dark: a deep indigo-violet base with static glows of accent colour, faux-glass cards (a translucent tinted fill, a thin light border, rounded corners) and Inter with tabular figures. The palette, card shape, type scale and the Compose pieces that draw them live in one Android library module, `design`, which `hub` and `tv` both depend on. The Ride Hub has no light theme and ignores the system setting; the Telemetry Overlay keeps its TV sizes but uses the same palette and card, so a colour means the same thing on the phone and the TV. To fit its cards, the overlay draws Inter in its large-text cut, tracked a little tighter, and leaves step names without tabular figures.

## Considered Options

- **Palette as plain ARGB constants in `shared`:** keeps one module fewer and `shared` Compose-free, but the glass card, backdrop and buttons are Compose code both apps need, and would be written twice and drift.
- **Real backdrop blur (RenderEffect or a library such as Haze):** the more literal glassmorphism, but over a mostly still backdrop the blur barely shows, it adds a dependency and GPU work during rides, and the rider asked for subtle.
- **Dark by default with a light theme kept:** the rider wants dark only; a second scheme would be kept up for nobody.
- **A rider-facing accent picker now:** deferred until the rider has lived with the look; presets chosen now would be guesses. Tokens make it a one-file change in the meantime.

## Consequences

- Four modules: `hub`, `tv`, `shared` (messages and both ends of the link, plain JVM) and `design` (look, Android and Compose).
- Every colour on either app comes from a `design` token; screens hold no hard-coded colours. A contrast test over the tokens guards retuning.
- Orange and red are reserved for intensity and "over the band", and red also for Signal Lost, errors and what removes or deletes something (`Lost`, `LostText`); the accent is never orange or red.
- Inter is bundled in the APKs (a few hundred KB each).
