# Changelog

## [Unreleased]

### Added

- JSON Schema contracts and fail-closed scenario catalog loader.
- Guarded scenario runner with single-use approvals.
- Hash-chained, file-backed run store.
- Spring Boot composition root. `orchestrator.store-dir` is required.

### Changed

- Jackson and JUnit versions are managed by Spring Boot 4.1.4 (Jackson 3.2.1 to 3.1.9, JUnit 6.1.3 to 6.0.3).
- Library logging goes through Logback.

### Fixed

- Closed runs reject further log entries; late terminal callbacks are ignored.
- An executor-reported orphan now blocks the environment.
- Malformed verify results are rejected before they are persisted.
- The orphan block is checked after the environment slot is reserved.
- Unfinished runs are marked orphaned when the store opens.
- An `Error` from the executor now orphans the run instead of freeing the environment.
