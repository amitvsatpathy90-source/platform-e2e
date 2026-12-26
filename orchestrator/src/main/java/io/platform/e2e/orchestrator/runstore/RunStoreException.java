package io.platform.e2e.orchestrator.runstore;

/**
 * Store I/O or lock failure.
 */
public class RunStoreException extends RuntimeException {

    public RunStoreException(String message) {

        super(message);
    }

    public RunStoreException(String message, Throwable cause) {

        super(message, cause);
    }
}
