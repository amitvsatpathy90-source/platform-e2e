# ADR-10: File-backed append-only run store

Status: Accepted (2026-12-21)

## Context

Run state and approval consumption lived in memory. A restart re-enabled consumed approvals and lost
track of runs whose side effects (AWS resources) were still live.

## Decision

- One JSONL file per run; each line is a hash-chained entry (ADR-06). `approvals.log` is the consumed-approval ledger.
- Every write is fsynced before the call returns. `GuardedScenarioRunner` writes `run.started` before the
  executor starts; executors write their own write-ahead entries through `ValidatedStart.log()`.
- Single writer: `FileLock` on `store.lock`. A second instance refuses to start.
- At open: truncate an unterminated trailing line (never acknowledged); any other corruption stops startup.
- After any write failure the store refuses writes until restart.
- Run and approval ids must be canonical UUIDs (schema alignment, path-traversal control).
- A run is closed after `run.terminal` or `orphan.cleared`; after `run.orphaned` only `orphan.cleared` is accepted.

## Alternatives

- Embedded database (SQLite/H2): rejected for now. It adds a dependency and hides the chain, which must
  stay inspectable as evidence. Wrong when run volume or concurrency outgrows one writer.
- In-memory only: rejected, fails the restart and replay cases.

## Consequences

- Approval consumed before `run.started`: a crash between the two burns the approval.
- Every `open()` reads every run log. Fine at lab scale; revisit past a few thousand runs.
- Directory fsync is best-effort; no power-loss guarantee on every OS.
- Local disk only.

## Wrong when

- More than one orchestrator instance is needed, or the data directory moves to a network filesystem.
