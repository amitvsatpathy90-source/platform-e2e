package io.platform.e2e.orchestrator.runstore;

import static io.platform.e2e.orchestrator.catalog.Environment.AWS;
import static io.platform.e2e.orchestrator.catalog.Environment.COMPOSE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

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

    private void reopen() {
        store.close();
        store = FileRunStore.open(root, clock);
    }

    private static String uuid() {
        return UUID.randomUUID().toString();
    }

    private static NewRun run(String approvalId, Environment env) {
        return new NewRun(uuid(), "detection-stopped", env, SHA, null, approvalId, 1_000L);
    }

    private Path runFile(NewRun r) {
        return root.resolve("runs").resolve(r.runId() + ".jsonl");
    }

    @Test
    void approvalStaysConsumedAcrossReopen() {
        String approval = uuid();
        NewRun first = run(approval, AWS);
        store.begin(first);
        reopen();
        assertThrows(ApprovalAlreadyUsedException.class, () -> store.begin(run(approval, AWS)));
        assertEquals(RunStatus.RUNNING, store.load(first.runId()).status());
    }

    @Test
    void approvalCannotBeUsedTwiceInOneSession() {
        String approval = uuid();
        store.begin(run(approval, AWS));
        assertThrows(ApprovalAlreadyUsedException.class, () -> store.begin(run(approval, AWS)));
    }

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
        assertEquals(nasty, store.load(r.runId()).entries().getLast().payload());
    }

    @Test
    void reconcileOrphansUnfinishedRunAndBlocksItsEnvironment() {
        NewRun r = run(null, AWS);
        store.begin(r);
        store.append(r.runId(), "aws.apply.begin", "vpc");
        reopen();
        assertEquals(List.of(r.runId()), store.reconcile());
        RunRecord rec = store.load(r.runId());
        assertEquals(RunStatus.ORPHANED, rec.status());
        assertTrue(rec.entries().getLast().payload().contains("aws.apply.begin"));
        assertTrue(store.isBlocked(AWS));
        assertFalse(store.isBlocked(COMPOSE));
        assertEquals(List.of(), store.reconcile()); // idempotent
        reopen();
        assertTrue(store.isBlocked(AWS)); // block survives another restart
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
        assertEquals(List.of(), store.reconcile());
        assertEquals(RunStatus.PASSED, store.load(r.runId()).status());
    }

    @Test
    void clearOrphanChecksPreconditions() {
        NewRun r = run(null, COMPOSE);
        store.begin(r);
        assertThrows(IllegalStateException.class, () -> store.clearOrphan(r.runId(), "note"));
        assertThrows(IllegalArgumentException.class, () -> store.clearOrphan(r.runId(), "  "));
    }

    @Test
    void tornTrailingLineIsDiscardedOnOpen() throws Exception {
        NewRun r = run(null, COMPOSE);
        store.begin(r);
        store.close();
        Files.writeString(runFile(r), "{\"seq\":1,\"atEp", StandardOpenOption.APPEND);
        store = FileRunStore.open(root, clock);
        assertEquals(1, store.load(r.runId()).entries().size());
        store.append(r.runId(), "compose.stop.begin", "x");
        assertEquals(2, store.load(r.runId()).entries().size());
    }

    @Test
    void tamperedEntryFailsStartup() throws Exception {
        NewRun r = run(null, COMPOSE);
        store.begin(r);
        store.close();
        Files.writeString(runFile(r), Files.readString(runFile(r)).replace(SHA, "b".repeat(64)));
        assertThrows(RunStoreCorruptException.class, () -> FileRunStore.open(root, clock));
    }

    @Test
    void secondInstanceOnSameDirectoryIsRefused() {
        assertThrows(RunStoreException.class, () -> FileRunStore.open(root, clock));
    }

    @Test
    void runIdCannotEscapeTheStoreDirectory() {
        assertThrows(IllegalArgumentException.class, () -> store.load("../../etc/passwd"));
        assertThrows(IllegalArgumentException.class, () -> store.append("../evil", "note.added", "x"));
    }
}
