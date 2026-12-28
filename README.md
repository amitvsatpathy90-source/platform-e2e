# platform-e2e

Orchestrator for allow-listed end-to-end scenarios: JSON Schema contracts, a guarded runner and a
hash-chained run store.

**Status:** integration in progress. No target verifier or executor exists yet, so every start is rejected.

## Requirements

- Java 21
- Maven

## Build and test

```sh
mvn -f orchestrator/pom.xml verify
```

## Run

```sh
java -jar orchestrator/target/orchestrator-0.1.0-SNAPSHOT.jar --orchestrator.store-dir=/absolute/path
```

The process is non-web: it loads the catalog, recovers the store and exits.

## Configuration

| Property                 | Required | Meaning                                                         |
|--------------------------|----------|-----------------------------------------------------------------|
| `orchestrator.store-dir` | Yes      | Absolute path on local disk. Holds run logs and used approvals. |

Deleting or changing the store directory loses used approvals and orphan blocks.
Only one instance can use a store at a time.

The scenario catalog is packaged in the JAR from `contracts/`. Changing it requires a rebuild.

Design decisions are in `docs/adr/`.
