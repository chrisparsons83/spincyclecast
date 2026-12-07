# Coding standards

Read during review. Seams, test shape and assertion rules are in the V1 spec's
"Testing Decisions" (issue #26); this file adds the rules easy to miss.

## Tests

- A test that starts or resumes a ride must end it or cancel its recording
  scope before it returns. `runTest` advances virtual time at cleanup, and a
  live `RideRecorder` then schedules a delay every second forever, so the
  suite hangs instead of failing.
- A test cancels and joins every scope it launched on a real dispatcher
  (`cancelAndJoin`) before it closes the database those coroutines use. A
  coroutine still running at `database.close()` throws on a worker thread, and
  the next `runTest` in that JVM fails with `UncaughtExceptionsBeforeTest`:
  the failing test is the victim, not the cause. The leaker's stack is the
  `Exception in thread` line in `**/build/test-results/**/*.xml`, which `./check`
  and CI fail on.

## Decisions

- A change that departs from an ADR's Consequences (a different library,
  seam or storage choice) adds a new ADR saying why, or amends the old one.
