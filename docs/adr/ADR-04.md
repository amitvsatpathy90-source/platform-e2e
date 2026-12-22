# ADR-04: networknt json-schema-validator 3.x for contract validation

Status: Accepted (2026-12-21)

## Context

- Contracts are JSON Schema 2020-12 files and the single source of truth (ADR-02).
- The catalog and run records must be validated fail-closed before use.

## Decision

- `com.networknt:json-schema-validator` 3.0.9, pinned exactly. No ranges.
- `ContractSchema` is the only wrapper: schemas are loaded once from the classpath, format assertions are
  enabled, and any library exception is reported as a validation problem.
- Schema `$id` values are absolute `.invalid` URIs, so nothing resolves over the network.

## Alternatives

- 2.x line (Jackson 2, Java 8+): rejected for consistency with ADR-03.
- Hand-written Java validation: rejected. It drifts from the schema and the console cannot reuse it.

## Consequences

- The README states minor releases can contain breaking changes. Every bump needs a full contract-suite run.
- The library assumes schemas are trusted. Ours are bundled on the classpath.
- Patterns use only constructs identical in JDK and ECMA-262 regex. No ECMA regex factory is configured.
- Evaluation limits (`maxEvaluationSteps`, `maxEvaluationDepth`) are not set. They become mandatory when
  run records from untrusted input (console or API) are validated.
- Default schema retrieval can use the network. Blocking it is not configured.
- Duplicate JSON keys: validator and mapper parse the same string independently.
- SLF4J has no provider, so library logging is dropped (see ADR-09).

## Wrong when

- A schema starts using `$ref` to anything other than a local fragment.
- Untrusted documents reach `validate` before limits and retrieval blocking exist.
