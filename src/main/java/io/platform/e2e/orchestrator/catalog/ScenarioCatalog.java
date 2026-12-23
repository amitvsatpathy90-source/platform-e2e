package io.platform.e2e.orchestrator.catalog;

import java.util.Optional;

/**
 * Read-only allow-list of scenarios.
 */
public interface ScenarioCatalog {

    /**
     * @return the scenario for this exact id, empty if not allow-listed
     */
    Optional<Scenario> find(String id);

    /**
     * @return SHA-256 hex of the catalog source; binds approvals to a catalog version
     */
    String sha256();
}
