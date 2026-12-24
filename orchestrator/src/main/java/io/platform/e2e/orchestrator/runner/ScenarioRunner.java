package io.platform.e2e.orchestrator.runner;

import io.platform.e2e.orchestrator.runrecord.RunStatus;

/**
 * Public runner contract; the only start path for fault-runner and console callers.
 */
public interface ScenarioRunner {

    /**
     * @throws ScenarioRejectedException if any guard fails
     */
    RunHandle start(StartRequest request);

    RunStatus status(String runId);

    void abort(String runId);
}
