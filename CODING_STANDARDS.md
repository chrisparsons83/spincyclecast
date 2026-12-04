# Coding standards

Read during review. Seams, test shape and assertion rules are in the V1 spec's
"Testing Decisions" (issue #26); this file adds the rules easy to miss.

## Tests

- A test that starts or resumes a ride must end it or cancel its recording
  scope before it returns. `runTest` advances virtual time at cleanup, and a
  live `RideRecorder` then schedules a delay every second forever, so the
  suite hangs instead of failing.
