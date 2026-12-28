package io.platform.e2e.orchestrator.runstore;

import io.platform.e2e.orchestrator.catalog.Environment;
import io.platform.e2e.orchestrator.runrecord.RunRecord;

import java.util.regex.Pattern;

/**
 * Durable, append-only run log and approval ledger. Single writer.
 */
public interface RunStore {

    /**
     * Canonical lowercase UUID; also guards file names against path traversal.
     *
     * <pre>
     * 550e8400-e29b-41d4-a716-446655440000
     * 8 hex    : time_low
     * 4 hex    : time_mid
     * 4 hex    : version (1st char) + time_hi
     * 4 hex    : variant (leading bits) + clock_seq
     * 12 hex   : node
     * </pre>
     */
    Pattern UUID_PATTERN = Pattern.compile("^[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}$");

    /**
     * Consumes the approval (if any), then durably writes the first entry.
     *
     * @throws ApprovalAlreadyUsedException if the approval was consumed before, in any session
     */
    RunRecord begin(NewRun run);

    /**
     * Durably appends one entry to the run's hash chain.
     *
     * @throws RunClosedException if the run is closed to this entry type
     */
    void append(String runId, String type, String payload);

    /**
     * @return the record folded from the run's entries; throws if the chain is invalid
     */
    RunRecord load(String runId);

    /**
     * Marks a non-terminal run ORPHANED and blocks its environment. No-op for terminal runs.
     */
    void markOrphaned(String runId, String reason);

    /**
     * Operator action: records verified teardown and unblocks the environment.
     */
    void clearOrphan(String runId, String note);

    /**
     * @return true while an uncleared orphaned run exists on this environment
     */
    boolean isBlocked(Environment environment);
}
