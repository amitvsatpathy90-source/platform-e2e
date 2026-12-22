package io.platform.e2e.orchestrator.runner;

import io.platform.e2e.orchestrator.catalog.Environment;

import java.time.Instant;

/**
 * Human approval bound to one scenario, environment and catalog version. Single use.
 */
public record Approval(String approvalId, String scenarioId, Environment environment,
                       String catalogSha256, String approvedBy, Instant expiresAt) {
}
