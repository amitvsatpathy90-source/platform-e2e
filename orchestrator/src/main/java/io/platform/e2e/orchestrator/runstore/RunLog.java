package io.platform.e2e.orchestrator.runstore;

/**
 * Write-ahead log handle for one run. Lifecycle entry types are reserved to the guard.
 */
public interface RunLog {

    /**
     * Durably appends an entry before the caller performs the side effect it describes.
     *
     * @throws IllegalArgumentException for a reserved lifecycle type
     */
    void append(String type, String payload);
}
