package io.platform.e2e.orchestrator.runstore;

import io.platform.e2e.orchestrator.catalog.Environment;

/**
 * Facts recorded in a run's first entry. approvalId and contextSha256 may be null.
 */
public record NewRun(String runId, String scenarioId, Environment environment, String catalogSha256,
                     String contextSha256, String approvalId, long startedAtEpochMs) {

    public NewRun {

        if (!RunStore.UUID_PATTERN.matcher(runId).matches()) throw new IllegalArgumentException("bad run id");

        if (approvalId != null && !RunStore.UUID_PATTERN.matcher(approvalId).matches()) {

            throw new IllegalArgumentException("bad approval id");
        }
    }
}
