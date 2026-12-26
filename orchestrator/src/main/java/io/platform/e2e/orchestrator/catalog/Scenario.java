package io.platform.e2e.orchestrator.catalog;

import java.time.Duration;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * One allow-listed scenario. Mirrors contracts/scenario-catalog.schema.json.
 */
public record Scenario(String id, String title, Set<Environment> environments, boolean approvalRequired,
                       Duration maxDuration, Set<String> expectPass, Set<String> expectFail) {

    private static final Pattern SCENARIO_ID = Pattern.compile("^[a-z][a-z0-9-]{2,47}$");

    public Scenario {

        if (!SCENARIO_ID.matcher(id).matches()) throw new IllegalArgumentException("bad scenario id: " + id);

        environments = Set.copyOf(environments);
        expectPass = Set.copyOf(expectPass);
        expectFail = Set.copyOf(expectFail);

        if (environments.isEmpty()) throw new IllegalArgumentException("no environments: " + id);

        if (maxDuration.isZero() || maxDuration.isNegative()) {

            throw new IllegalArgumentException("bad duration: " + id);
        }

        // Mirrors the schema if/then: aws always needs approval.
        if (environments.contains(Environment.AWS) && !approvalRequired) {

            throw new IllegalArgumentException("aws scenario must require approval: " + id);
        }
    }
}
