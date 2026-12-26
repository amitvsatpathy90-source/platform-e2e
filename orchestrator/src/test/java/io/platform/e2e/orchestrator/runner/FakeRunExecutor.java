package io.platform.e2e.orchestrator.runner;

import io.platform.e2e.orchestrator.runrecord.RunStatus;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Test double: no side effects. Reached only through GuardedScenarioRunner, so guards are identical to real.
 */
public final class FakeRunExecutor implements RunExecutor {

    private final Map<String, RunStatus> statuses = new ConcurrentHashMap<>();
    private final Map<String, Runnable> terminals = new ConcurrentHashMap<>();

    @Override
    public void execute(ValidatedStart start, Runnable onTerminal) {

        statuses.put(start.runId(), RunStatus.RUNNING);
        terminals.put(start.runId(), onTerminal);
    }

    @Override
    public RunStatus status(String runId) {

        return statuses.get(runId);
    }

    @Override
    public void abort(String runId) {

        finish(runId, RunStatus.ABORTED);
    }

    /**
     * Test hook: drive a run to a terminal status.
     */
    public void finish(String runId, RunStatus terminal) {

        statuses.put(runId, terminal);

        Runnable r = terminals.remove(runId);

        if (r != null) r.run();
    }

    /**
     * @return number of runs the executor was actually asked to start
     */
    public int startedCount() {
        return statuses.size();
    }
}
