package io.platform.e2e.orchestrator.runner;

import io.platform.e2e.orchestrator.catalog.Environment;
import io.platform.e2e.orchestrator.catalog.Scenario;
import io.platform.e2e.orchestrator.catalog.ScenarioCatalog;
import io.platform.e2e.orchestrator.runrecord.RunStatus;
import io.platform.e2e.orchestrator.runstore.ApprovalAlreadyUsedException;
import io.platform.e2e.orchestrator.runstore.NewRun;
import io.platform.e2e.orchestrator.runstore.RunClosedException;
import io.platform.e2e.orchestrator.runstore.RunLog;
import io.platform.e2e.orchestrator.runstore.RunStore;

import java.time.Clock;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Single enforcement point for starting scenario runs.
 * Fail-closed: a rejected request never reaches the executor.
 * The run store is the source of truth for run state and approvals.
 */
public final class GuardedScenarioRunner implements ScenarioRunner {

    private static final Logger LOG = LoggerFactory.getLogger(GuardedScenarioRunner.class);

    private static final Set<String> RESERVED = Set.of("run.started", "run.terminal", "run.orphaned", "orphan.cleared");

    private final ScenarioCatalog catalog;
    private final TargetVerifier verifier;
    private final RunStore store;
    private final RunExecutor executor;
    private final Clock clock;

    private final Map<Environment, String> active = new ConcurrentHashMap<>(); // one run per environment

    public GuardedScenarioRunner(ScenarioCatalog catalog, TargetVerifier verifier, RunStore store,
                                 RunExecutor executor, Clock clock) {
        this.catalog = catalog;
        this.verifier = verifier;
        this.store = store;
        this.executor = executor;
        this.clock = clock;
    }

    /**
     * Admits the request, reserves the environment and launches the run.
     *
     * @throws ScenarioRejectedException if any guard fails
     */
    @Override
    public RunHandle start(StartRequest req) {

        Scenario scenario = allowedScenario(req);
        Environment env = req.environment();
        String approvalId = checkApproval(req, scenario);

        verifier.verify(env); // verify environment

        String runId = reserve(env);

        try {

            checkNotBlocked(env); // after reserve check availability to close check-then-act race

            record(runId, scenario, env, approvalId);

        } catch (Exception | Error failure) {

            active.remove(env, runId); // nothing launched yet

            throw failure;
        }

        launch(runId, scenario, env, approvalId);

        return new RunHandle(runId);
    }

    @Override
    public RunStatus status(String runId) {

        return store.load(runId).status();
    }

    @Override
    public void abort(String runId) {

        executor.abort(runId);
    }

    /**
     * Resolves the scenario and confirms it may run on the requested environment.
     */
    private Scenario allowedScenario(StartRequest req) {

        Scenario scenario = catalog.find(req.scenarioId())
                .orElseThrow(() -> new ScenarioRejectedException("scenario not allow-listed"));

        if (!scenario.environments().contains(req.environment())) {

            throw new ScenarioRejectedException("scenario not allowed on " + req.environment().wire());
        }

        return scenario;
    }

    /**
     * Validates the approval when one is required.
     *
     * @return the approval id to consume, or null if none is required
     */
    private String checkApproval(StartRequest req, Scenario scenario) {

        if (!scenario.approvalRequired() && req.environment() != Environment.AWS) return null;

        Approval a = req.approval();

        if (a == null) throw new ScenarioRejectedException("approval required");

        if (!RunStore.UUID_PATTERN.matcher(a.approvalId()).matches()) {

            throw new ScenarioRejectedException("malformed approval id");
        }

        boolean bound = a.scenarioId().equals(scenario.id())
                && a.environment() == req.environment()
                && a.catalogSha256().equals(catalog.sha256()); // stale after any catalog change

        if (!bound) throw new ScenarioRejectedException("approval does not match request");

        if (!a.expiresAt().isAfter(clock.instant())) throw new ScenarioRejectedException("approval expired");
        
        return a.approvalId();
    }

    /**
     * Rejects an environment with an uncleared orphan. Caller holds its slot.
     */
    private void checkNotBlocked(Environment env) {

        if (store.isBlocked(env)) {

            throw new ScenarioRejectedException("environment blocked by an uncleared orphaned run");
        }
    }

    /**
     * Takes the environment's single run slot.
     *
     * @return the new run id
     */
    private String reserve(Environment env) {

        String runId = UUID.randomUUID().toString();

        if (active.putIfAbsent(env, runId) != null) throw new ScenarioRejectedException("environment busy");

        return runId;
    }

    /**
     * Persists the run start and consumes the approval.
     */
    private void record(String runId, Scenario scenario, Environment env, String approvalId) {

        try {

            NewRun newRun = new NewRun(
                    runId,
                    scenario.id(),
                    env,
                    catalog.sha256(),
                    null,
                    approvalId,
                    clock.millis()
            );

            store.begin(newRun);

        } catch (ApprovalAlreadyUsedException e) {

            throw new ScenarioRejectedException("approval already used");
        }
    }

    /**
     * Returns a write-ahead log that refuses lifecycle entry types.
     */
    private RunLog logFor(String runId) {

        return (type, payload) -> {

            if (RESERVED.contains(type)) throw new IllegalArgumentException("reserved entry type: " + type);

            store.append(runId, type, payload);
        };
    }

    /**
     * Hands the run to the executor. Any exception or {@link Error} orphans the run.
     * The slot is released only once the orphan is persisted.
     */
    private void launch(String runId, Scenario scenario, Environment env, String approvalId) {

        try {
            ValidatedStart start = new ValidatedStart(runId, scenario, env, approvalId, logFor(runId));

            executor.execute(start, () -> onTerminal(runId, env));

        } catch (Exception | Error failure) {

            // side effects unknown: block until an operator verifies teardown
            try {
                store.markOrphaned(runId, "launch failed: " + failure.getClass().getSimpleName());

                active.remove(env, runId);

            } catch (Exception | Error storeFailure) {

                failure.addSuppressed(storeFailure); // keep the slot held
            }

            throw failure;
        }
    }

    /**
     * Records the outcome and frees the environment slot; orphans stay blocked.
     */
    private void onTerminal(String runId, Environment env) {

        RunStatus s = executor.status(runId);

        try {
            if (s != null && s.isTerminal() && s != RunStatus.ORPHANED) {

                store.append(runId, "run.terminal", s.name());

            } else {
                store.markOrphaned(runId, "terminal callback with status " + s); // blocks the environment
            }

        } catch (RunClosedException ignored) {

            LOG.warn("late terminal callback ignored: runId={} status={}", runId, s);
        }

        active.remove(env, runId); // a failed append above keeps the slot held
    }
}
