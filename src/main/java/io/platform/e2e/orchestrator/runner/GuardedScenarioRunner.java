package io.platform.e2e.orchestrator.runner;

import io.platform.e2e.orchestrator.catalog.Environment;
import io.platform.e2e.orchestrator.catalog.Scenario;
import io.platform.e2e.orchestrator.catalog.ScenarioCatalog;
import io.platform.e2e.orchestrator.runrecord.RunLog;
import io.platform.e2e.orchestrator.runrecord.RunStatus;
import io.platform.e2e.orchestrator.runstore.ApprovalAlreadyUsedException;
import io.platform.e2e.orchestrator.runstore.NewRun;
import io.platform.e2e.orchestrator.runstore.RunStore;

import java.time.Clock;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Single enforcement point: allow-list, environment, approval, target identity, orphan block, single-flight.
 * Fail-closed: any unmet check throws ScenarioRejectedException before the executor is touched.
 * The run store is the source of truth for run state and consumed approvals.
 */
public final class GuardedScenarioRunner implements ScenarioRunner {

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

    @Override
    public RunHandle start(StartRequest req) {
        Scenario scenario = catalog.find(req.scenarioId())
                .orElseThrow(() -> new ScenarioRejectedException("scenario not allow-listed"));
        Environment env = req.environment();
        if (!scenario.environments().contains(env)) {
            throw new ScenarioRejectedException("scenario not allowed on " + env.wire());
        }
        boolean needsApproval = scenario.approvalRequired() || env == Environment.AWS;
        if (needsApproval) checkApproval(req, scenario);
        verifier.verify(env);
        if (store.isBlocked(env)) {
            throw new ScenarioRejectedException("environment blocked by an uncleared orphaned run");
        }

        String runId = UUID.randomUUID().toString();
        if (active.putIfAbsent(env, runId) != null) throw new ScenarioRejectedException("environment busy");
        boolean started = false;
        try {
            String approvalId = needsApproval ? req.approval().approvalId() : null;
            store.begin(new NewRun(runId, scenario.id(), env, catalog.sha256(), null, approvalId, clock.millis()));
            RunLog log = (type, payload) -> {
                if (RESERVED.contains(type)) throw new IllegalArgumentException("reserved entry type: " + type);
                store.append(runId, type, payload);
            };
            try {
                executor.execute(new ValidatedStart(runId, scenario, env, approvalId, log),
                        () -> onTerminal(runId, env));
            } catch (RuntimeException e) {
                // side effects unknown: block the environment until an operator verifies teardown
                store.markOrphaned(runId, "executor failed during start: " + e.getClass().getSimpleName());
                throw e;
            }
            started = true;
        } catch (ApprovalAlreadyUsedException e) {
            throw new ScenarioRejectedException("approval already used");
        } finally {
            if (!started) active.remove(env, runId);
        }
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

    private void onTerminal(String runId, Environment env) {
        RunStatus s = executor.status(runId);
        if (s != null && s.isTerminal()) {
            store.append(runId, "run.terminal", s.name());
        } else {
            store.markOrphaned(runId, "terminal callback with status " + s);
        }
        active.remove(env, runId); // a failed append above leaves the slot held (fail-closed)
    }

    private void checkApproval(StartRequest req, Scenario scenario) {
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
    }
}
