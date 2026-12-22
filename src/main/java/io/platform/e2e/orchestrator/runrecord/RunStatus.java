package io.platform.e2e.orchestrator.runrecord;

/**
 * Run lifecycle. ORPHANED is set only by startup reconciliation.
 */
public enum RunStatus {
    RUNNING, TEARING_DOWN, PASSED, FAILED, ABORTED, ORPHANED;

    public boolean isTerminal() {
        return this == PASSED || this == FAILED || this == ABORTED || this == ORPHANED;
    }
}
