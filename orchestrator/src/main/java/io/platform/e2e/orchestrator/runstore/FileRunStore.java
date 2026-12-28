package io.platform.e2e.orchestrator.runstore;

import io.platform.e2e.orchestrator.catalog.Environment;
import io.platform.e2e.orchestrator.runrecord.RunRecord;
import io.platform.e2e.orchestrator.runstore.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * File-backed run store. Single writer, local disk only.
 */
public final class FileRunStore implements RunStore, AutoCloseable {

    private static final Pattern VERIFY_PAYLOAD = Pattern.compile("V[1-9]:(true|false)"); // matches record schema ids

    private final Clock clock;
    private final DurableFiles files = new DurableFiles();
    private final RunLogFiles log;
    private final ApprovalLedger approvals;
    private final StoreLock lock;

    private final Map<String, Environment> blocked = new HashMap<>(); // uncleared orphans

    private FileRunStore(Path root, Clock clock) throws IOException {
        this.clock = clock;
        Files.createDirectories(root);
        this.log = new RunLogFiles(root, files);
        this.approvals = new ApprovalLedger(root, files);
        this.lock = StoreLock.acquire(root); // last, so nothing leaks it
    }

    /**
     * Locks, repairs and validates the store, then orphans unfinished runs.
     */
    public static FileRunStore open(Path root, Clock clock) {
        FileRunStore store = null;
        try {
            store = new FileRunStore(root, clock);
            store.recover();
            return store;

        } catch (IOException e) {
            closeQuietly(store);
            throw new RunStoreException("cannot open store " + root + ": " + e.getMessage(), e);

        } catch (RuntimeException e) {
            closeQuietly(store);
            throw e;
        }
    }

    @Override
    public synchronized RunRecord begin(NewRun run) {
        files.checkWritable();

        if (log.exists(run.runId())) throw new IllegalArgumentException("run already exists: " + run.runId());

        if (run.approvalId() != null) approvals.consume(run.approvalId(), run.runId(), clock.millis());

        log.create(run.runId(), run.startedAtEpochMs(), RunEntryCodec.startedPayload(run));

        return load(run.runId());
    }

    /**
     * Validates and durably appends one entry to a run.
     */
    @Override
    public synchronized void append(String runId, String type, String payload) {

        requireValidPayload(type, payload); // log entries are permanent

        requireAppendable(runId, type); // keep closed runs immutable, allow only orphan clearance

        log.append(runId, clock.millis(), type, payload);
    }

    /**
     * Terminal and cleared runs are closed; an orphaned run accepts only its clearance.
     *
     * @throws RunClosedException if the last entry does not allow this type
     */
    private void requireAppendable(String runId, String type) {

        String last = log.tail(runId).type();

        boolean clearing = RunProjection.TYPE_ORPHAN_CLEARED.equals(type);

        boolean allowed = switch (last) {

            case RunProjection.TYPE_RUN_TERMINAL, RunProjection.TYPE_ORPHAN_CLEARED -> false;

            case RunProjection.TYPE_RUN_ORPHANED -> clearing;

            default -> !clearing;
        };

        if (!allowed) throw new RunClosedException(runId, last, type);
    }

    /**
     * Rejects payloads that the projection cannot read back faithfully.
     *
     * @throws IllegalArgumentException if a verify result is malformed
     */
    private static void requireValidPayload(String type, String payload) {

        if (!RunProjection.TYPE_VERIFY_RESULT.equals(type)) return;

        if (payload == null || !VERIFY_PAYLOAD.matcher(payload).matches()) {

            throw new IllegalArgumentException("verify.result payload must be V<1-9>:<true|false>");
        }
    }

    @Override
    public synchronized RunRecord load(String runId) {
        return RunProjection.project(runId, log.read(runId));
    }

    @Override
    public synchronized void markOrphaned(String runId, String reason) {

        RunRecord r = load(runId);

        if (r.status().isTerminal()) return;

        append(runId, "run.orphaned", reason);

        blocked.put(runId, r.environment());
    }

    @Override
    public synchronized void clearOrphan(String runId, String note) {

        if (note == null || note.isBlank()) {

            throw new IllegalArgumentException("clearing an orphan needs a teardown note");
        }

        if (!blocked.containsKey(runId)) {

            throw new IllegalStateException("not an uncleared orphan: " + runId);
        }

        append(runId, "orphan.cleared", note);

        blocked.remove(runId);
    }

    @Override
    public synchronized boolean isBlocked(Environment environment) {

        return blocked.containsValue(environment);
    }

    @Override
    public synchronized void close() {

        lock.close();
    }

    private void recover() throws IOException {

        approvals.recover();

        for (String runId : log.runIds()) {

            if (!log.recover(runId)) continue;

            RunRecord runRecord = load(runId);

            if (!runRecord.status().isTerminal()) {

                // lock is held, so no live writer owns this run
                markOrphaned(runId, "recovered at startup; last entry " + runRecord.entries().getLast().type());

            } else if (RunProjection.isUnclearedOrphan(runRecord)) {

                blocked.put(runId, runRecord.environment());
            }
        }
    }

    /**
     * Releases the lock if a store was partially constructed; ignores failures.
     */
    private static void closeQuietly(FileRunStore store) {

        if (store != null) store.close();
    }
}
