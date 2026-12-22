# ADR-01: A2A not adopted

Status: Accepted

## Context

The operator agent drafts and narrates; a deterministic runner executes allow-listed scenarios.
Agent-to-agent delegation would add a second authority able to start runs.

## Decision

Do not adopt A2A. One agent proposes; the guarded runner decides. Context is a pinned static file
whose SHA-256 is recorded in each run record.

## Consequences

- No inter-agent protocol surface to secure or version.
- Revisit only if a second agent needs to initiate runs independently.
