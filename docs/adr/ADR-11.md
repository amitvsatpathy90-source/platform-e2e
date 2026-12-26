# ADR-11: Orphaned runs block their environment until an operator clears them

Status: Accepted (2026-12-21)

## Context

A crash or an executor failure leaves unknown live resources. The 20 Dec teardown shows the cost of assuming otherwise.

## Decision

- `FileRunStore.open()` appends `run.orphaned` to every non-terminal run. ORPHANED is sticky.
- An executor that throws during start also orphans the run, because side effects are unknown.
- An uncleared orphan blocks all starts on that environment. `clearOrphan(runId, note)` requires a note
  stating how teardown was verified and appends `orphan.cleared`.

## Alternatives

- Auto-clear after a timeout: rejected. It hides live cost and state.
- Block globally: rejected. Compose orphans must not block AWS.

## Consequences

- A clear note is operator-asserted, not machine-verified.
- Teardown verification by the runner is a later slice; until then clearing is manual.

## Wrong when

- The runner can verify teardown itself; then clearing becomes an automated, recorded step.

