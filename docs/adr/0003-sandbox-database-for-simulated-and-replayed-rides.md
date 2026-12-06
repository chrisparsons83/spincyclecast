# Simulated and replayed rides run in a separate Sandbox database, never alongside real history

Coding agents build and test the app with simulated and replayed Telemetry Sources (ADR 0002), so fake rides will be recorded constantly. Real history feeds the Steady Watts suggestion, the gap check (14+ days off) and the Workout Shape rotation, so one fake ride that leaks into it changes what the rider is offered. Rather than tag each ride with its source and trust every query to filter on it forever, choosing a simulated or replayed Telemetry Source switches the whole app onto a **Sandbox**: a separate Room database seeded from a snapshot of the real one. Agents then exercise real post-ride suggestions, shape rotation and history views on realistic data, and nothing done there can reach real history.

## Considered Options

- **A `source` column on each ride, filtered in every query:** one database and simpler to set up, but correctness depends on every present and future history, trend and evidence query remembering the filter, and one slip pollutes the rider's Steady Watts evidence.
- **Don't record fake rides at all:** no pollution, but post-ride screens, summaries and suggestions could then never be tested without the real bike.

## Consequences

- Two database files with the same schema. Migrations run on both, and the Sandbox can be thrown away and re-seeded at any time from a reset button in debug settings.
- A replay reads its source ride from the real database (read-only) while writing into the Sandbox.
- Export and restore cover only the real database; the Sandbox is never exported.
- A Sandbox ride with a Ride Queue still writes its private YouTube playlist to the rider's real account, so the TV end is rehearsed end to end. YouTube isn't history, but the Sandbox must never touch the real rides' playlists: the snapshot drops their playlist IDs, and resetting the Sandbox deletes the playlists its own rides wrote.
