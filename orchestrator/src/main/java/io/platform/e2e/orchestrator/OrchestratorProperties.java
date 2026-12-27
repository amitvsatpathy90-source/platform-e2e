package io.platform.e2e.orchestrator;

import java.nio.file.Path;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * External configuration.
 *
 * @param storeDir absolute run store directory; holds used approvals and orphan blocks
 */
@ConfigurationProperties("orchestrator")
public record OrchestratorProperties(String storeDir) {

    public OrchestratorProperties {

        // relative paths change with the working directory and hide prior state
        if (storeDir == null || storeDir.isBlank() || !Path.of(storeDir).isAbsolute()) {

            throw new IllegalArgumentException("orchestrator.store-dir must be an absolute path");
        }
    }
}
