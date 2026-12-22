package io.platform.e2e.orchestrator.runner;

import io.platform.e2e.orchestrator.catalog.Environment;
import io.platform.e2e.orchestrator.catalog.Scenario;
import io.platform.e2e.orchestrator.runrecord.RunLog;

/**
 * Proof a start passed every guard. Package-private constructor: only GuardedScenarioRunner can mint one.
 */
public final class ValidatedStart {

    private final String runId;
    private final Scenario scenario;
    private final Environment environment;
    private final String approvalId;
    private final RunLog log;

    ValidatedStart(String runId, Scenario scenario, Environment environment, String approvalId, RunLog log) {
        this.runId = runId;
        this.scenario = scenario;
        this.environment = environment;
        this.approvalId = approvalId;
        this.log = log;
    }

    public String runId() {
        return runId;
    }

    public Scenario scenario() {
        return scenario;
    }

    public Environment environment() {
        return environment;
    }

    /**
     * @return approval id, or null if the scenario needed none
     */
    public String approvalId() {
        return approvalId;
    }

    /**
     * @return write-ahead log for this run; append before each side effect
     */
    public RunLog log() {
        return log;
    }
}
