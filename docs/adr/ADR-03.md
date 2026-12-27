# ADR-03: Jackson 3 with untyped mapping at the catalog boundary

Status: Accepted (2026-12-21)

## Context

- json-schema-validator 3.x requires Java 17+ and Jackson 3 (group and package `tools.jackson`).
  `jackson-annotations` stays on its 2.x coordinates.
- The catalog loader reads a small, already schema-validated document.

## Decision

- Depend directly on `tools.jackson.core:jackson-databind`, version managed by Spring Boot (3.1.9 with 4.1.4); one shared `JsonMapper`, default config.
- Read the validated document as `Map` and `List` (`readValue(String, Map.class)`). No `JsonNode`, no annotations.
- The unchecked casts are valid only after `ContractSchema.validate` returns no problems.
  `ScenarioCatalogLoader.parse` enforces that order.

## Alternatives

- Typed binding into records: rejected. Records are hand-matched to the schema (ADR-02), and binding adds a
  second mapping layer with its own failure modes (unknown properties, enum case).
- `JsonNode` tree: rejected. The 3.x accessor surface was not verified against current docs.
- Jackson 2: rejected. The validator 3.x line needs Jackson 3, and running both doubles the parsing surface.

## Consequences

- Unchecked casts live in `ScenarioCatalogLoader`. Schema-first ordering plus the schema-violation and
  malformed-JSON tests contain them.
- No run-record JSON serialisation yet; tests use a hand-written serialiser.
- 3.1.x is the LTS line per the Jackson wiki; Boot 4.1 manages it.

## Wrong when

- The catalog nests deeper than two levels, or run records must round-trip: switch to typed binding and drop the casts.
- A Boot upgrade moves off the LTS line and policy requires LTS: pin it.
