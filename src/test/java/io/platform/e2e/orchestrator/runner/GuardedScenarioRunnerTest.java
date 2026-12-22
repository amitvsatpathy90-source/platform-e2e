package io.platform.e2e.orchestrator.runner;

import static io.platform.e2e.orchestrator.catalog.Environment.AWS;
import static io.platform.e2e.orchestrator.catalog.Environment.COMPOSE;
import static io.platform.e2e.orchestrator.catalog.Environment.K8S;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.platform.e2e.orchestrator.catalog.Environment;
import io.platform.e2e.orchestrator.catalog.Scenario;
import io.platform.e2e.orchestrator.catalog.ScenarioCatalog;
import io.platform.e2e.orchestrator.catalog.StaticScenarioCatalog;
import io.platform.e2e.orchestrator.runrecord.RunStatus;
import io.platform.e2e.orchestrator.runstore.RunLog;
import io.platform.e2e.orchestrator.runstore.FileRunStore;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import io.platform.e2e.orchestrator.runstore.RunLog;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;

/**
 * Guard contract, run against the real FileRunStore.
 */
class GuardedScenarioRunnerTest {

    private static final Instant NOW = Instant.parse("2026-12-20T10:00:00Z");
    private static final String SHA = "a".repeat(64);
    private static final TargetVerifier OK = env -> {
    };

    @TempDir
    Path root;

    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private final FakeRunExecutor executor = new FakeRunExecutor();
    private final Scenario gated = new Scenario("detection-stopped", "t", Set.of(COMPOSE, AWS), true,
            Duration.ofMinutes(5), Set.of(), Set.of("V3"));
    private final Scenario local = new Scenario("backend-stall", "t", Set.of(COMPOSE, K8S), false,
            Duration.ofMinutes(5), Set.of("V1"), Set.of());
    private final ScenarioCatalog catalog = new StaticScenarioCatalog(List.of(gated, local), SHA);
    private FileRunStore store;
    private GuardedScenarioRunner runner;

    @BeforeEach
    void open() {
        store = FileRunStore.open(root, clock);
        runner = new GuardedScenarioRunner(catalog, OK, store, executor, clock);
    }

    @AfterEach
    void close() {
        store.close();
    }

    private static String id(long n) {
        return new UUID(0L, n).toString();
    }

    private Approval approval(String approvalId, Environment env, String sha, Instant expires) {
        return new Approval(approvalId, gated.id(), env, sha, "amit", expires);
    }

    private Approval valid(String approvalId) {
        return approval(approvalId, AWS, SHA, NOW.plusSeconds(60));
    }

    private StartRequest awsStart(Approval a) {
        return new StartRequest(gated.id(), AWS, a);
    }

    private StartRequest localStart() {
        return new StartRequest(local.id(), COMPOSE, null);
    }

    private GuardedScenarioRunner restart() { // simulates a process restart over the same store directory
        store.close();
        store = FileRunStore.open(root, clock);
        store.reconcile();
        return new GuardedScenarioRunner(catalog, OK, store, new FakeRunExecutor(), clock);
    }

    private void assertRejected(String reason, Executable action) {
        ScenarioRejectedException ex = assertThrows(ScenarioRejectedException.class, action);
        assertTrue(ex.getMessage().contains(reason), ex.getMessage());
        assertEquals(0, executor.startedCount(), "executor must not be reached");
    }

    @Test
    void unknownScenarioIsRejected() {
        assertRejected("not allow-listed", () -> runner.start(new StartRequest("nope", COMPOSE, null)));
    }

    @Test
    void scenarioOutsideItsEnvironmentsIsRejected() {
        assertRejected("not allowed on aws", () -> runner.start(new StartRequest(local.id(), AWS, null)));
    }

    @Test
    void awsWithoutApprovalIsRejected() {
        assertRejected("approval required", () -> runner.start(awsStart(null)));
    }

    @Test
    void ungatedLocalScenarioNeedsNoApproval() {
        assertNotNull(runner.start(localStart()).runId());
        assertEquals(1, executor.startedCount());
    }

    @Test
    void approvalForAnotherEnvironmentIsRejected() {
        Approval composeOnly = approval(id(1), COMPOSE, SHA, NOW.plusSeconds(60));
        assertRejected("does not match", () -> runner.start(awsStart(composeOnly)));
    }

    @Test
    void approvalFromStaleCatalogIsRejected() {
        Approval stale = approval(id(2), AWS, "b".repeat(64), NOW.plusSeconds(60));
        assertRejected("does not match", () -> runner.start(awsStart(stale)));
    }

    @Test
    void expiredApprovalIsRejected() {
        assertRejected("expired", () -> runner.start(awsStart(approval(id(3), AWS, SHA, NOW))));
    }

    @Test
    void malformedApprovalIdIsRejected() {
        assertRejected("malformed", () -> runner.start(awsStart(approval("bad id", AWS, SHA, NOW.plusSeconds(60)))));
    }

    @Test
    void approvalCannotBeReplayed() {
        Approval a = valid(id(4));
        RunHandle h = runner.start(awsStart(a));
        executor.finish(h.runId(), RunStatus.PASSED); // frees the environment slot
        ScenarioRejectedException ex = assertThrows(ScenarioRejectedException.class, () -> runner.start(awsStart(a)));
        assertTrue(ex.getMessage().contains("already used"));
    }

    @Test
    void approvalCannotBeReplayedAfterRestart() {
        Approval a = valid(id(5));
        RunHandle h = runner.start(awsStart(a));
        executor.finish(h.runId(), RunStatus.PASSED);
        GuardedScenarioRunner restarted = restart();
        ScenarioRejectedException ex =
                assertThrows(ScenarioRejectedException.class, () -> restarted.start(awsStart(a)));
        assertTrue(ex.getMessage().contains("already used"));
    }

    @Test
    void secondRunOnBusyEnvironmentIsRejectedUntilFirstEnds() {
        RunHandle first = runner.start(localStart());
        ScenarioRejectedException ex = assertThrows(ScenarioRejectedException.class, () -> runner.start(localStart()));
        assertTrue(ex.getMessage().contains("busy"));
        executor.finish(first.runId(), RunStatus.PASSED);
        assertNotNull(runner.start(localStart()));
    }

    @Test
    void targetMismatchIsRejected() {
        TargetVerifier mismatch = env -> {
            throw new ScenarioRejectedException("target mismatch");
        };
        GuardedScenarioRunner strict = new GuardedScenarioRunner(catalog, mismatch, store, executor, clock);
        ScenarioRejectedException ex = assertThrows(ScenarioRejectedException.class, () -> strict.start(localStart()));
        assertTrue(ex.getMessage().contains("target mismatch"));
        assertEquals(0, executor.startedCount());
    }

    @Test
    void terminalStatusIsPersisted() {
        RunHandle h = runner.start(localStart());
        assertEquals(RunStatus.RUNNING, runner.status(h.runId()));
        executor.finish(h.runId(), RunStatus.FAILED);
        assertEquals(RunStatus.FAILED, runner.status(h.runId()));
    }

    @Test
    void executorFailureOrphansTheRunAndBlocksTheEnvironment() {
        RunExecutor broken = new RunExecutor() {
            @Override
            public void execute(ValidatedStart s, Runnable onTerminal) {
                throw new IllegalStateException("boom");
            }

            @Override
            public RunStatus status(String runId) {
                return RunStatus.RUNNING;
            }

            @Override
            public void abort(String runId) {
            }
        };
        GuardedScenarioRunner r = new GuardedScenarioRunner(catalog, OK, store, broken, clock);
        assertThrows(IllegalStateException.class, () -> r.start(localStart()));
        ScenarioRejectedException ex = assertThrows(ScenarioRejectedException.class, () -> r.start(localStart()));
        assertTrue(ex.getMessage().contains("orphaned"));
    }

    @Test
    void orphanedRunBlocksEnvironmentUntilCleared() {
        RunHandle h = runner.start(localStart()); // never finished: simulates a crash
        GuardedScenarioRunner restarted = restart();
        ScenarioRejectedException ex =
                assertThrows(ScenarioRejectedException.class, () -> restarted.start(localStart()));
        assertTrue(ex.getMessage().contains("orphaned"));
        assertEquals(RunStatus.ORPHANED, restarted.status(h.runId()));
        store.clearOrphan(h.runId(), "teardown verified: no tasks");
        assertNotNull(restarted.start(localStart()));
    }

    @Test
    void executorCannotForgeLifecycleEntries() {
        AtomicReference<RunLog> log = new AtomicReference<>();
        RunExecutor capture = new RunExecutor() {
            @Override
            public void execute(ValidatedStart s, Runnable onTerminal) {
                log.set(s.log());
            }

            @Override
            public RunStatus status(String runId) {
                return RunStatus.RUNNING;
            }

            @Override
            public void abort(String runId) {
            }
        };
        RunHandle h = new GuardedScenarioRunner(catalog, OK, store, capture, clock).start(localStart());
        assertThrows(IllegalArgumentException.class, () -> log.get().append("run.terminal", "PASSED"));
        log.get().append("compose.stop.begin", "rpe-detection");
        assertEquals(2, store.load(h.runId()).entries().size());
    }
}
