package io.platform.e2e.orchestrator.runstore;

/**
 * The run no longer accepts this entry type.
 */
public final class RunClosedException extends RunStoreException {

    public RunClosedException(String runId, String lastType, String type) {

        super("run " + runId + " is closed after " + lastType + "; rejected " + type);
    }
}
