# ADR-09: Logback as the SLF4J provider

Status: Accepted on merge (proved by `contextStartsWithBundledCatalog`)

## Context

SLF4J had no provider, so library logging was silently dropped.

## Decision

Use Logback through `spring-boot-starter`, with Boot defaults.

## Alternatives

- No provider: rejected, hides library warnings.
- Log4j2: rejected, extra configuration with no current need.

## Consequences

- Root level stays INFO; library DEBUG output may include document content.
- Logs are not evidence. The run store is.

## Wrong when

- Logs are shipped off the host: add structured output and redaction first.
