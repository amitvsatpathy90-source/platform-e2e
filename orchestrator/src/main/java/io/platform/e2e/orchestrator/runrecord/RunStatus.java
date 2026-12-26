package io.platform.e2e.orchestrator.runrecord;

/**
 * Run lifecycle. ORPHANED means teardown is unverified and blocks the environment.
 */
public enum RunStatus {
    RUNNING, TEARING_DOWN, PASSED, FAILED, ABORTED, ORPHANED;

    public boolean isTerminal() {

        return this == PASSED || this == FAILED || this == ABORTED || this == ORPHANED;
    }
}
