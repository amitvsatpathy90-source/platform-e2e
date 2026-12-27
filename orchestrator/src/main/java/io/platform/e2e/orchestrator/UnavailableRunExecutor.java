package io.platform.e2e.orchestrator;

import io.platform.e2e.orchestrator.runner.RunExecutor;
import io.platform.e2e.orchestrator.runner.ValidatedStart;
import io.platform.e2e.orchestrator.runrecord.RunStatus;

/**
 * Fail-closed placeholder until a real executor exists.
 */
final class UnavailableRunExecutor implements RunExecutor {

    /**
     * @throws UnsupportedOperationException always
     */
    @Override
    public void execute(ValidatedStart start, Runnable onTerminal) {

        throw new UnsupportedOperationException("no executor configured");
    }

    /**
     * @return null, as no run is ever tracked
     */
    @Override
    public RunStatus status(String runId) {
        return null;
    }

    /**
     * @throws UnsupportedOperationException always
     */
    @Override
    public void abort(String runId) {
        throw new UnsupportedOperationException("no executor configured");
    }
}
