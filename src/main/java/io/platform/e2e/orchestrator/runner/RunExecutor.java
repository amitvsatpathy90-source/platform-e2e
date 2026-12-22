package io.platform.e2e.orchestrator.runner;

import io.platform.e2e.orchestrator.runrecord.RunStatus;

/**
 * Performs the run. Only reachable through GuardedScenarioRunner.
 */
public interface RunExecutor {

    /**
     * Starts the run. Append a write-ahead entry via start.log() before each side effect.
     *
     * @param onTerminal must be called exactly once, after status() reports a terminal status
     */
    void execute(ValidatedStart start, Runnable onTerminal);

    RunStatus status(String runId);

    void abort(String runId);
}
