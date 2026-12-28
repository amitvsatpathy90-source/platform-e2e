package io.platform.e2e.orchestrator.runner;

import static io.platform.e2e.orchestrator.catalog.Environment.AWS;
import static io.platform.e2e.orchestrator.catalog.Environment.COMPOSE;
import static io.platform.e2e.orchestrator.catalog.Environment.K8S;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.platform.e2e.orchestrator.catalog.Environment;
import io.platform.e2e.orchestrator.catalog.Scenario;
import io.platform.e2e.orchestrator.catalog.ScenarioCatalog;
import io.platform.e2e.orchestrator.catalog.StaticScenarioCatalog;
import io.platform.e2e.orchestrator.runrecord.RunStatus;
import io.platform.e2e.orchestrator.runstore.FileRunStore;
import io.platform.e2e.orchestrator.runstore.RunLog;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import io.platform.e2e.orchestrator.runstore.RunStore;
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

    private final Scenario gated = new Scenario(
            "detection-stopped",
            "t",
            Set.of(COMPOSE, AWS),
            true,
            Duration.ofMinutes(5),
            Set.of(),
            Set.of("V3"));

    private final Scenario local = new Scenario(
            "backend-stall",
            "t",
            Set.of(COMPOSE, K8S),
            false,
            Duration.ofMinutes(5),
            Set.of("V1"),
            Set.of());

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

    // helpers --------------------------------------------------------------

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

    /**
     * Simulates a process restart over the same store directory.
     */
    private GuardedScenarioRunner restart() {

        store.close();

        store = FileRunStore.open(root, clock);

        return new GuardedScenarioRunner(catalog, OK, store, new FakeRunExecutor(), clock);
    }

    /**
     * Executor whose execute() blows up — used to provoke the orphan path.
     */
    private static RunExecutor brokenOnExecute() {

        return new RunExecutor() {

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
                // not exercised by these tests
            }
        };
    }

    /**
     * Executor that keeps the callback so a test can fire it repeatedly.
     */
    private static RunExecutor capturingCallback(AtomicReference<Runnable> sink) {

        return new RunExecutor() {

            @Override
            public void execute(ValidatedStart s, Runnable onTerminal) {

                sink.set(onTerminal);
            }

            @Override
            public RunStatus status(String runId) {

                return RunStatus.PASSED;
            }

            @Override
            public void abort(String runId) {
                // not exercised by these tests
            }
        };
    }

    /**
     * Executor whose execute() throws an Error.
     */
    private static RunExecutor failingWith(Error error) {

        return new RunExecutor() {

            @Override
            public void execute(ValidatedStart s, Runnable onTerminal) {

                throw error;
            }

            @Override
            public RunStatus status(String runId) {

                return RunStatus.RUNNING;
            }

            @Override
            public void abort(String runId) {
                // not exercised by these tests
            }
        };
    }

    /**
     * Real store whose markOrphaned always fails.
     */
    private RunStore orphanWriteFails() {

        return (RunStore) Proxy.newProxyInstance(

                RunStore.class.getClassLoader(),

                new Class<?>[]{RunStore.class},

                (proxy, method, args) -> {

                    // Fail markOrphaned before delegating to simulate a store write error.
                    if (method.getName().equals("markOrphaned")) throw new IllegalStateException("disk full");

                    try {
                        return method.invoke(store, args);

                    } catch (InvocationTargetException e) {

                        throw e.getCause();
                    }
                });
    }

    /**
     * Executor that hands its RunLog back to the test via the given sink.
     */
    private static RunExecutor capturingLog(AtomicReference<RunLog> sink) {

        return new RunExecutor() {

            @Override
            public void execute(ValidatedStart s, Runnable onTerminal) {

                sink.set(s.log());
            }

            @Override
            public RunStatus status(String runId) {

                return RunStatus.RUNNING;
            }

            @Override
            public void abort(String runId) {
                // not exercised by these tests
            }
        };
    }

    private void assertRejected(String reason, Executable action) {

        ScenarioRejectedException ex = assertThrows(ScenarioRejectedException.class, action);

        assertTrue(ex.getMessage().contains(reason), ex.getMessage());

        assertEquals(0, executor.startedCount(), "executor must not be reached");
    }

    // allow-list and environment guards ------------------------------------

    @Test
    void unknownScenarioIsRejected() {

        var req = new StartRequest("nope", COMPOSE, null);

        assertRejected("not allow-listed", () -> runner.start(req));
    }

    @Test
    void scenarioOutsideItsEnvironmentsIsRejected() {

        var req = new StartRequest(local.id(), AWS, null);

        assertRejected("not allowed on aws", () -> runner.start(req));
    }

    @Test
    void ungatedLocalScenarioNeedsNoApproval() {

        assertNotNull(runner.start(localStart()).runId());

        // Exactly one run should have been dispatched to the executor.
        assertEquals(1, executor.startedCount());
    }

    // approval guards ------------------------------------------------------

    @Test
    void awsWithoutApprovalIsRejected() {

        var req = awsStart(null);

        assertRejected("approval required", () -> runner.start(req));
    }

    @Test
    void approvalForAnotherEnvironmentIsRejected() {

        Approval composeOnly = approval(id(1), COMPOSE, SHA, NOW.plusSeconds(60));

        var req = awsStart(composeOnly);

        assertRejected("does not match", () -> runner.start(req));
    }

    @Test
    void approvalFromStaleCatalogIsRejected() {

        Approval stale = approval(id(2), AWS, "b".repeat(64), NOW.plusSeconds(60));

        var req = awsStart(stale);

        assertRejected("does not match", () -> runner.start(req));
    }

    @Test
    void expiredApprovalIsRejected() {

        var req = awsStart(approval(id(3), AWS, SHA, NOW));

        assertRejected("expired", () -> runner.start(req));
    }

    @Test
    void malformedApprovalIdIsRejected() {

        var req = awsStart(approval("bad id", AWS, SHA, NOW.plusSeconds(60)));

        assertRejected("malformed", () -> runner.start(req));
    }

    @Test
    void approvalCannotBeReplayed() {

        Approval a = valid(id(4));

        RunHandle h = runner.start(awsStart(a));

        executor.finish(h.runId(), RunStatus.PASSED); // frees the environment slot

        var replay = awsStart(a);

        ScenarioRejectedException ex = assertThrows(ScenarioRejectedException.class, () -> runner.start(replay));

        // Replay must be rejected with an "already used" message.
        assertTrue(ex.getMessage().contains("already used"));
    }

    @Test
    void approvalCannotBeReplayedAfterRestart() {

        Approval a = valid(id(5));

        RunHandle h = runner.start(awsStart(a));

        executor.finish(h.runId(), RunStatus.PASSED);

        GuardedScenarioRunner restarted = restart();

        var replay = awsStart(a);

        ScenarioRejectedException ex = assertThrows(ScenarioRejectedException.class, () -> restarted.start(replay));

        // The usage record must survive restart, so replay is still rejected.
        assertTrue(ex.getMessage().contains("already used"));
    }

    // environment slot guards ----------------------------------------------

    @Test
    void secondRunOnBusyEnvironmentIsRejectedUntilFirstEnds() {
        RunHandle first = runner.start(localStart());

        var second = localStart();

        ScenarioRejectedException ex = assertThrows(ScenarioRejectedException.class, () -> runner.start(second));

        assertTrue(ex.getMessage().contains("busy"));

        executor.finish(first.runId(), RunStatus.PASSED);

        // Once the first run terminates, the slot is freed and a new run is allowed.
        assertNotNull(runner.start(localStart()));
    }

    @Test
    void targetMismatchIsRejected() {

        TargetVerifier mismatch = env -> {

            throw new ScenarioRejectedException("target mismatch");
        };

        GuardedScenarioRunner strict = new GuardedScenarioRunner(catalog, mismatch, store, executor, clock);

        var req = localStart();

        ScenarioRejectedException ex = assertThrows(ScenarioRejectedException.class, () -> strict.start(req));

        assertTrue(ex.getMessage().contains("target mismatch"));

        // The executor must never see the run.
        assertEquals(0, executor.startedCount());
    }

    // status persistence ---------------------------------------------------

    @Test
    void terminalStatusIsPersisted() {

        RunHandle h = runner.start(localStart());

        assertEquals(RunStatus.RUNNING, runner.status(h.runId()));

        executor.finish(h.runId(), RunStatus.FAILED);

        // When the executor reports FAILED, the store must reflect that.
        assertEquals(RunStatus.FAILED, runner.status(h.runId()));
    }

    // failure and orphan handling ------------------------------------------

    @Test
    void executorFailureOrphansTheRunAndBlocksTheEnvironment() {

        GuardedScenarioRunner r = new GuardedScenarioRunner(catalog, OK, store, brokenOnExecute(), clock);

        var first = localStart();

        assertThrows(IllegalStateException.class, () -> r.start(first));

        // A second start on the same env must be blocked because the first is orphaned.
        var second = localStart();

        ScenarioRejectedException ex = assertThrows(ScenarioRejectedException.class, () -> r.start(second));

        assertTrue(ex.getMessage().contains("orphaned"));
    }

    @Test
    void executorErrorOrphansTheRunAndBlocksTheEnvironment() {

        Error error = new AssertionError("error");

        var failing = new GuardedScenarioRunner(catalog, OK, store, failingWith(error), clock);

        var first = localStart();

        // The original Error must propagate unchanged, not be swallowed or wrapped.
        assertSame(error, assertThrows(AssertionError.class, () -> failing.start(first)));

        assertTrue(store.isBlocked(COMPOSE));

        var second = localStart();

        ScenarioRejectedException ex = assertThrows(ScenarioRejectedException.class, () -> failing.start(second));

        // A new start must be rejected with a "blocked" message.
        assertTrue(ex.getMessage().contains("blocked"), ex.getMessage());
    }

    @Test
    void slotStaysHeldWhenOrphanCannotBeRecorded() {

        Error error = new AssertionError("error");

        var failing = new GuardedScenarioRunner(catalog, OK, orphanWriteFails(), failingWith(error), clock);

        var first = localStart();

        AssertionError thrown = assertThrows(AssertionError.class, () -> failing.start(first));

        // Store failure is attached as suppressed so the original Error is not masked.
        assertEquals("disk full", thrown.getSuppressed()[0].getMessage());

        var second = localStart();

        ScenarioRejectedException ex = assertThrows(ScenarioRejectedException.class, () -> failing.start(second));

        // Because the orphan write failed, the slot remains held and rejects new runs as "busy".
        assertTrue(ex.getMessage().contains("busy"), ex.getMessage());
    }

    @Test
    void duplicateTerminalCallbackIsIgnored() {

        AtomicReference<Runnable> callback = new AtomicReference<>();

        var r = new GuardedScenarioRunner(catalog, OK, store, capturingCallback(callback), clock);

        String runId = r.start(localStart()).runId();

        callback.get().run();
        callback.get().run();

        // The second callback must not append another terminal entry.
        assertEquals(2, store.load(runId).entries().size());

        // The first callback's terminal status remains unchanged.
        assertEquals(RunStatus.PASSED, r.status(runId));
    }

    @Test
    void lateCallbackOnOrphanedRunIsIgnored() {

        AtomicReference<Runnable> callback = new AtomicReference<>();

        var r = new GuardedScenarioRunner(catalog, OK, store, capturingCallback(callback), clock);

        String runId = r.start(localStart()).runId();

        store.markOrphaned(runId, "operator");

        callback.get().run();

        // A late callback must not replace the orphaned status.
        assertEquals(RunStatus.ORPHANED, r.status(runId));

        // The orphan continues blocking the environment until cleared.
        assertTrue(store.isBlocked(COMPOSE));
    }

    @Test
    void orphanedRunBlocksEnvironmentUntilCleared() {

        RunHandle h = runner.start(localStart()); // never finished: simulates a crash

        GuardedScenarioRunner restarted = restart();

        // The orphaned run must still block COMPOSE after restart, and store status ORPHANED.
        var req = localStart();

        ScenarioRejectedException ex = assertThrows(ScenarioRejectedException.class, () -> restarted.start(req));

        assertTrue(ex.getMessage().contains("orphaned"));

        assertEquals(RunStatus.ORPHANED, restarted.status(h.runId()));

        // Once an operator clears the orphan, the environment is usable again.
        store.clearOrphan(h.runId(), "teardown verified: no tasks");

        assertNotNull(restarted.start(localStart()));
    }

    @Test
    void executorReportedOrphanBlocksEnvironmentWithoutRestart() {

        String runId = runner.start(localStart()).runId();

        executor.finish(runId, RunStatus.ORPHANED);

        assertEquals(RunStatus.ORPHANED, runner.status(runId));

        assertTrue(store.isBlocked(COMPOSE));

        // A new start must be rejected with a "blocked" message.
        var req = localStart();

        ScenarioRejectedException ex = assertThrows(ScenarioRejectedException.class, () -> runner.start(req));

        assertTrue(ex.getMessage().contains("blocked"), ex.getMessage());
    }

    // ------------------------------------------------------------------ log forging guard

    @Test
    void executorCannotForgeLifecycleEntries() {

        AtomicReference<RunLog> sink = new AtomicReference<>();

        RunHandle h = new GuardedScenarioRunner(catalog, OK, store, capturingLog(sink), clock).start(localStart());

        RunLog log = sink.get();

        // A run.terminal entry is lifecycle-owned, the executor must not be able to write it.
        assertThrows(IllegalArgumentException.class, () -> log.append("run.terminal", "PASSED"));

        log.append("compose.stop.begin", "rpe-detection");

        // Store must contain exactly the two runner-authored entries.
        assertEquals(2, store.load(h.runId()).entries().size());
    }

    /**
     * An orphan landing after the block check must not admit a run.
     */
    @Test
    void orphanReportedAfterBlockCheckCannotAdmitAnotherRun() {

        // Hook that fires a one-shot action right after isBlocked() is called.
        AtomicReference<Runnable> afterCheck = new AtomicReference<>(() -> {});

        // Runner backed by a proxied store that triggers the hook after isBlocked.
        var race = new GuardedScenarioRunner(catalog, OK, hooked(afterCheck), executor, clock);

        String first = race.start(localStart()).runId();

        afterCheck.set(() -> executor.finish(first, RunStatus.ORPHANED)); // forces the interleaving

        // A second start must still be rejected, the orphan is recorded before admission
        var second = localStart();

        assertThrows(ScenarioRejectedException.class, () -> race.start(second));

        // Only the first run may have reached the executor.
        assertEquals(1, executor.startedCount());
    }

    /**
     * Real store that runs a one-shot hook after isBlocked.
     */
    private RunStore hooked(AtomicReference<Runnable> afterCheck) {

        return (RunStore) Proxy.newProxyInstance(

                RunStore.class.getClassLoader(),

                new Class<?>[]{RunStore.class},

                (proxy, method, args) -> {

                    try {
                        Object result = method.invoke(store, args);

                        if (method.getName().equals("isBlocked")) {

                            // After isBlocked returns, run the one-shot hook (and disarm it).
                            afterCheck.getAndSet(() -> {}).run();
                        }
                        return result;

                    } catch (InvocationTargetException e) {

                        throw e.getCause(); // to preserve the original exception
                    }
                });
    }
}
