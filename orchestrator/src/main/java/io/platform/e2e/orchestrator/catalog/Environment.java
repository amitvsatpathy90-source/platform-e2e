package io.platform.e2e.orchestrator.catalog;

import java.util.Locale;

/**
 * Execution targets; wire ids match the JSON contracts.
 */
public enum Environment {
    COMPOSE, K8S, AWS;

    /**
     * @return lowercase id used in contracts
     */
    public String wire() {
        return name().toLowerCase(Locale.ROOT);
    }

    /**
     * @return the environment for a lowercase wire id; throws on unknown ids
     */
    public static Environment fromWire(String id) {

        for (Environment e : values()) {

            if (e.wire().equals(id)) return e;
        }

        throw new IllegalArgumentException("unknown environment: " + id);
    }
}
