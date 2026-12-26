package io.platform.e2e.orchestrator.runrecord;

import io.platform.e2e.orchestrator.catalog.Environment;

import java.util.List;

/**
 * Mirrors contracts/run-record.schema.json. A broken entry chain cannot be constructed.
 */
public record RunRecord(
        String runId,
        String scenarioId,
        Environment environment,
        String catalogSha256,
        String contextSha256,
        String approvalId,
        RunStatus status,
        long startedAtEpochMs,
        Long endedAtEpochMs,
        List<VerifyResult> verify,
        String evidenceManifestSha256,
        List<RunEntry> entries) {

    /**
     * One V-check outcome, e.g. id "V3".
     */
    public record VerifyResult(String id, boolean passed) {
    }

    public RunRecord {

        verify = List.copyOf(verify);

        entries = List.copyOf(entries);

        if (!RunEntry.verify(entries)) {

            throw new IllegalArgumentException("entry chain invalid: " + runId);
        }
    }
}
