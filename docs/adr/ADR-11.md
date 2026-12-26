# ADR-11: Orphaned runs block their environment until an operator clears them

Status: Accepted (2026-12-26)

Acceptance history: This ADR was first marked Accepted on 2026-12-21. The decision was subsequently amended to make `FileRunStore.open()` own startup reconciliation. That amended behavior merged in [PR #7](https://github.com/amitvsatpathy90-source/platform-e2e/pull/7) at [commit `812688f65ca517378ac88e8fc028f9047751f6e0`](https://github.com/amitvsatpathy90-source/platform-e2e/commit/812688f65ca517378ac88e8fc028f9047751f6e0). The amended decision was reconfirmed after the merge and successful [PR validation run #13](https://github.com/amitvsatpathy90-source/platform-e2e/actions/runs/51949074178) and [post-merge main run #14](https://github.com/amitvsatpathy90-source/platform-e2e/actions/runs/51950534514) on 2026-12-26.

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

