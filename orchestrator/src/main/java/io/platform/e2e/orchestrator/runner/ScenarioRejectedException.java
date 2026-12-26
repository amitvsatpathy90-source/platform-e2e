package io.platform.e2e.orchestrator.runner;

/**
 * A guard refused the start. Message is safe to show to the operator.
 */
public final class ScenarioRejectedException extends RuntimeException {

    public ScenarioRejectedException(String reason) {

        super(reason);
    }
}
