package io.platform.e2e.orchestrator;

import io.platform.e2e.orchestrator.catalog.Environment;
import io.platform.e2e.orchestrator.runner.ScenarioRejectedException;
import io.platform.e2e.orchestrator.runner.TargetVerifier;

/**
 * Fail-closed placeholder until a real target verifier exists.
 */
final class RejectingTargetVerifier implements TargetVerifier {

    /**
     * @throws ScenarioRejectedException always
     */
    @Override
    public void verify(Environment environment) {

        throw new ScenarioRejectedException("no target verifier configured");
    }
}
