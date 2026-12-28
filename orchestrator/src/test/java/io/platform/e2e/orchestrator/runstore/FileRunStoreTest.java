package io.platform.e2e.orchestrator.runstore;

import static io.platform.e2e.orchestrator.catalog.Environment.AWS;
import static io.platform.e2e.orchestrator.catalog.Environment.COMPOSE;
import static org.junit.jupiter.api.Assertions.*;

import io.platform.e2e.orchestrator.catalog.Environment;
import io.platform.e2e.orchestrator.contract.ContractSchema;
import io.platform.e2e.orchestrator.runrecord.RunEntry;
import io.platform.e2e.orchestrator.runrecord.RunRecord;
import io.platform.e2e.orchestrator.runrecord.RunRecordJson;
import io.platform.e2e.orchestrator.runrecord.RunStatus;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FileRunStoreTest {

    private static final String SHA = "a".repeat(64);

    @TempDir
    Path root;

    private final Clock clock = Clock.fixed(Instant.parse("2026-12-20T10:00:00Z"), ZoneOffset.UTC);
    private FileRunStore store;

    @BeforeEach
    void open() {
        store = FileRunStore.open(root, clock);
    }

    @AfterEach
    void close() {
        store.close();
    }

    // helpers --------------------------------------------------------------

    private void reopen() {
        store.close();
        store = FileRunStore.open(root, clock);
    }

    private void openAndClose() {
        try (FileRunStore unexpected = FileRunStore.open(root, clock)) {
            fail("Expected FileRunStore.open to throw, but opened " + unexpected);
        }
    }

    private static String uuid() {
        return UUID.randomUUID().toString();
    }

    private static NewRun run(String approvalId, Environment env) {
        return new NewRun(
                uuid(),
                "detection-stopped",
                env,
                SHA,
                null,
                approvalId,
                1_000L
        );
    }

    private Path runFile(NewRun r) {
        return root.resolve("runs").resolve(r.runId() + ".jsonl");
    }

    // approval uniqueness --------------------------------------------------

    @Test
    void approvalStaysConsumedAcrossReopen() {
        String approval = uuid();
        NewRun first = run(approval, AWS);
        store.begin(first);

        reopen();

        NewRun replay = run(approval, AWS);
        assertThrows(ApprovalAlreadyUsedException.class, () -> store.begin(replay));
        assertEquals(RunStatus.ORPHANED, store.load(first.runId()).status());
    }

    @Test
    void approvalCannotBeUsedTwiceInOneSession() {
        String approval = uuid();
        store.begin(run(approval, AWS));

        NewRun replay = run(approval, AWS);
        assertThrows(ApprovalAlreadyUsedException.class, () -> store.begin(replay));
    }

    // append, hash chain, and schema ---------------------------------------

    @Test
    void appendExtendsAValidChainAndFoldsVerifyResults() {

        NewRun r = run(null, COMPOSE);

        store.begin(r);
        store.append(r.runId(), "compose.stop.begin", "rpe-detection");
        store.append(r.runId(), "verify.result", "V3:false");

        RunRecord rec = store.load(r.runId());

        assertEquals(3, rec.entries().size());
        assertTrue(RunEntry.verify(rec.entries()));
        assertEquals(List.of(new RunRecord.VerifyResult("V3", false)), rec.verify());
    }

    @Test
    void persistedRecordConformsToRunRecordSchema() {

        NewRun r = run(uuid(), AWS);

        store.begin(r);
        store.append(r.runId(), "verify.result", "V3:false");
        store.append(r.runId(), "run.terminal", "PASSED");

        RunRecord rec = store.load(r.runId());

        assertEquals(RunStatus.PASSED, rec.status());
        assertEquals(List.of(), ContractSchema.RUN_RECORD.validate(RunRecordJson.toJson(rec)));
    }

    @Test
    void payloadWithQuotesAndNewlinesRoundTrips() {

        NewRun r = run(null, COMPOSE);

        store.begin(r);

        String nasty = "line1\nline2 \"quoted\" \\ tab\t";

        store.append(r.runId(), "note.added", nasty);

        reopen();

        assertEquals(nasty, store.load(r.runId()).entries().get(1).payload());
    }

    // reconcile and orphan handling ----------------------------------------

    @Test
    void reopenOrphansUnfinishedRunWithoutExplicitReconcile() {

        NewRun r = run(null, AWS);

        store.begin(r);

        reopen();

        assertEquals(RunStatus.ORPHANED, store.load(r.runId()).status());
        assertTrue(store.isBlocked(AWS));
    }

    @Test
    void orphanedRunStaysBlockedAcrossRestartsUntilCleared() {

        NewRun r = run(null, AWS);

        store.begin(r);
        store.append(r.runId(), "aws.apply.begin", "vpc");

        reopen();

        RunRecord rec = store.load(r.runId());

        assertEquals(RunStatus.ORPHANED, rec.status());
        assertTrue(rec.entries().getLast().payload().contains("aws.apply.begin"));
        assertTrue(store.isBlocked(AWS));
        assertFalse(store.isBlocked(COMPOSE));

        int entries = rec.entries().size();

        reopen();

        assertTrue(store.isBlocked(AWS)); // block survives another restart
        assertEquals(entries, store.load(r.runId()).entries().size()); // no second orphan entry

        store.clearOrphan(r.runId(), "teardown verified: cluster inactive");

        assertFalse(store.isBlocked(AWS));

        reopen();

        assertFalse(store.isBlocked(AWS));
    }

    @Test
    void terminalRunIsNotOrphaned() {

        NewRun r = run(null, COMPOSE);

        store.begin(r);
        store.append(r.runId(), "run.terminal", "PASSED");

        reopen();

        assertEquals(RunStatus.PASSED, store.load(r.runId()).status());
    }

    @Test
    void clearOrphanChecksPreconditions() {

        NewRun r = run(null, COMPOSE);

        store.begin(r);

        String runId = r.runId();

        assertThrows(IllegalStateException.class, () -> store.clearOrphan(runId, "note"));
        assertThrows(IllegalArgumentException.class, () -> store.clearOrphan(runId, "  "));
    }

    // closed runs -----------------------------------------------------------

    @Test
    void appendAfterTerminalIsRejected() {

        String runId = finishedRun();

        // a terminal run rejects ordinary entries
        assertThrows(RunClosedException.class, () -> store.append(runId, "note.added", "late"));

        // a terminal run rejects a duplicate terminal entry
        assertThrows(RunClosedException.class, () -> store.append(runId, "run.terminal", "FAILED"));

        // rejected appends leave the log unchanged
        assertEquals(2, store.load(runId).entries().size());
    }

    @Test
    void onlyOrphanClearedMayFollowOrphaned() {

        NewRun r = run(null, COMPOSE);
        store.begin(r);
        String runId = r.runId();

        // clearance cannot be recorded before the run is orphaned.
        assertThrows(RunClosedException.class, () -> store.append(runId, "orphan.cleared", "too early"));

        store.markOrphaned(runId, "test");

        // an orphan accepts clearance only, not ordinary log entries.
        assertThrows(RunClosedException.class, () -> store.append(runId, "compose.stop.begin", "svc"));

        store.clearOrphan(runId, "teardown verified");

        // verified clearance removes the environment block.
        assertFalse(store.isBlocked(COMPOSE));
    }

    @Test
    void appendAfterOrphanClearedIsRejected() {

        NewRun r = run(null, COMPOSE);
        store.begin(r);
        String runId = r.runId();

        store.markOrphaned(runId, "test");
        store.clearOrphan(runId, "teardown verified");

        // a cleared orphan rejects any later entry.`
        assertThrows(RunClosedException.class, () -> store.append(runId, "note.added", "late"));
    }

    @Test
    void closedStateSurvivesReopen() {

        String runId = finishedRun();

        reopen();

        // reopening preserves the run's closed state
        assertThrows(RunClosedException.class, () -> store.append(runId, "note.added", "late"));
    }

    private String finishedRun() {

        NewRun r = run(null, COMPOSE);
        store.begin(r);
        store.append(r.runId(), "run.terminal", "PASSED");
        return r.runId();
    }

    // corruption, locking, and path guards ---------------------------------

    @Test
    void tornTrailingLineIsDiscardedOnOpen() throws Exception {

        NewRun r = run(null, COMPOSE);

        store.begin(r);
        store.close();

        Files.writeString(runFile(r), "{\"seq\":1,\"atEp", StandardOpenOption.APPEND);

        store = FileRunStore.open(root, clock);

        // torn line dropped; recovery appended to a valid chain
        assertEquals(2, store.load(r.runId()).entries().size());
        assertEquals("run.orphaned", store.load(r.runId()).entries().getLast().type());
    }

    @Test
    void tamperedEntryFailsStartup() throws Exception {

        NewRun r = run(null, COMPOSE);

        store.begin(r);
        store.close();

        Files.writeString(runFile(r), Files.readString(runFile(r)).replace(SHA, "b".repeat(64)));

        assertThrows(RunStoreCorruptException.class, this::openAndClose);
    }

    @Test
    void secondInstanceOnSameDirectoryIsRefused() {

        assertThrows(RunStoreException.class, this::openAndClose);
    }

    @Test
    void runIdCannotEscapeTheStoreDirectory() {

        assertThrows(IllegalArgumentException.class, () -> store.load("../../etc/passwd"));

        assertThrows(IllegalArgumentException.class, () -> store.append("../evil", "note.added", "x"));
    }

    /**
     * A bad verify payload must never reach disk or break reopen.
     */
    @Test
    void malformedVerifyResultIsRejectedBeforeItIsPersisted() {

        NewRun r = run(null, COMPOSE);

        store.begin(r);

        String runId = r.runId();

        for (String bad : new String[]{"V3", "V3:yes", "V0:true", "V3:false ", "", null}) {

            assertThrows(IllegalArgumentException.class, () -> store.append(runId, "verify.result", bad), bad);
        }

        reopen();

        assertTrue(store.load(runId).entries().stream().noneMatch(e -> "verify.result".equals(e.type())));
    }
}
