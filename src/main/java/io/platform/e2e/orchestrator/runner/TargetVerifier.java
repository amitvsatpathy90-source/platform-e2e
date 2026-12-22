package io.platform.e2e.orchestrator.runner;

import io.platform.e2e.orchestrator.catalog.Environment;

/**
 * Confirms the live target is the expected one (AWS account/region/cluster, kube or docker context).
 */
public interface TargetVerifier {

    /**
     * @throws ScenarioRejectedException on mismatch or if the target cannot be identified
     */
    void verify(Environment environment);
}
