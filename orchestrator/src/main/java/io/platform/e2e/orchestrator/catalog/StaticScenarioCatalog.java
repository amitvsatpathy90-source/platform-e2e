package io.platform.e2e.orchestrator.catalog;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * In-memory catalog. JSON loading and schema validation come in the next slice.
 */
public final class StaticScenarioCatalog implements ScenarioCatalog {

    private final Map<String, Scenario> byId = new HashMap<>();
    private final String sha256;

    public StaticScenarioCatalog(Collection<Scenario> scenarios, String sha256) {

        for (Scenario s : scenarios) {

            if (byId.put(s.id(), s) != null) {

                throw new IllegalArgumentException("duplicate scenario id: " + s.id());
            }
        }
        this.sha256 = sha256;
    }

    @Override
    public Optional<Scenario> find(String id) {

        return Optional.ofNullable(byId.get(id));
    }

    @Override
    public String sha256() {

        return sha256;
    }
}
