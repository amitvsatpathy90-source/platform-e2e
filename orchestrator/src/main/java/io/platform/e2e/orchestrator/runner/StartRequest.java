package io.platform.e2e.orchestrator.runner;

import io.platform.e2e.orchestrator.catalog.Environment;

/**
 * Untrusted input. approval is null when none was given.
 */
public record StartRequest(String scenarioId, Environment environment, Approval approval) {
}
