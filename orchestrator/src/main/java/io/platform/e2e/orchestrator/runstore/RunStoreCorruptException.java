package io.platform.e2e.orchestrator.runstore;

/**
 * A run log failed chain or format checks. Startup stops until an operator resolves it.
 */
public final class RunStoreCorruptException extends RunStoreException {

    public RunStoreCorruptException(String runId, String detail) {

        super("corrupt run log " + runId + ": " + detail);
    }
}
