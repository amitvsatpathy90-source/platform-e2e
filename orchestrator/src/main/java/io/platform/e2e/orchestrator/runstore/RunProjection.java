package io.platform.e2e.orchestrator.runstore;

import io.platform.e2e.orchestrator.catalog.Environment;
import io.platform.e2e.orchestrator.runrecord.RunEntry;
import io.platform.e2e.orchestrator.runrecord.RunRecord;
import io.platform.e2e.orchestrator.runrecord.RunStatus;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Replays a run's entries into its current state.
 */
final class RunProjection {

    // Run lifecycle events
    private static final String TYPE_RUN_STARTED = "run.started";
    static final String TYPE_RUN_TERMINAL = "run.terminal";
    static final String TYPE_RUN_ORPHANED = "run.orphaned";

    // Evidence and verification events
    private static final String TYPE_EVIDENCE_MANIFEST = "evidence.manifest";
    static final String TYPE_VERIFY_RESULT = "verify.result";

    // Orphan recovery
    static final String TYPE_ORPHAN_CLEARED = "orphan.cleared";

    private RunStatus status = RunStatus.RUNNING;
    private Long endedAt;
    private String manifest;
    private final List<RunRecord.VerifyResult> verify = new ArrayList<>();

    private RunProjection() {
    }

    /**
     * Builds the record; rejects malformed content.
     */
    static RunRecord project(String runId, List<RunEntry> entries) {

        RunEntry first = entries.getFirst();

        if (!TYPE_RUN_STARTED.equals(first.type())) {

            throw new RunStoreCorruptException(runId, "first entry is " + first.type());
        }

        try {
            Map<?, ?> header = RunEntryCodec.header(first.payload());

            RunProjection projection = new RunProjection();

            entries.forEach(projection::apply);

            String scenarioId = (String) header.get("scenarioId");

            Environment environment = Environment.fromWire((String) header.get("environment"));

            String catalogSha256 = (String) header.get("catalogSha256");
            String contextSha256 = (String) header.get("contextSha256");
            String approvalId = (String) header.get("approvalId");

            return new RunRecord(
                    runId,
                    scenarioId,
                    environment,
                    catalogSha256,
                    contextSha256,
                    approvalId,
                    projection.status,
                    first.atEpochMs(),
                    projection.endedAt,
                    projection.verify,
                    projection.manifest,
                    entries
            );

        } catch (RuntimeException ex) {

            throw new RunStoreCorruptException(runId, "bad entry content: " + ex.getClass().getSimpleName());
        }
    }

    /**
     * True if orphaned and not yet cleared.
     */
    static boolean isUnclearedOrphan(RunRecord run) {

        return run.status() == RunStatus.ORPHANED
                && run.entries()
                .stream()
                .noneMatch(entry -> TYPE_ORPHAN_CLEARED.equals(entry.type()));

    }

    private void apply(RunEntry entry) {

        switch (entry.type()) {

            case TYPE_RUN_TERMINAL -> terminate(entry);
            case TYPE_RUN_ORPHANED -> orphan(entry);
            case TYPE_VERIFY_RESULT -> addVerify(entry.payload());
            case TYPE_EVIDENCE_MANIFEST -> manifest = entry.payload();

            default -> { /* ignore other entry types */ }
        }
    }

    private void terminate(RunEntry e) {

        if (status == RunStatus.ORPHANED) return; // orphaned is sticky

        status = RunStatus.valueOf(e.payload());

        endedAt = e.atEpochMs();
    }

    private void orphan(RunEntry e) {

        status = RunStatus.ORPHANED;

        endedAt = e.atEpochMs();
    }

    /**
     * Parses a payload of the form {@code "<name>:<true|false>"} (e.g. {@code "V3:false"}).
     */
    private void addVerify(String payload) {

        String[] parts = payload.split(":", 2);

        verify.add(new RunRecord.VerifyResult(parts[0], Boolean.parseBoolean(parts[1])));
    }
}
