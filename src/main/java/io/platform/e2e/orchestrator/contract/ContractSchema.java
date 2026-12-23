package io.platform.e2e.orchestrator.contract;

import com.networknt.schema.Error; // [UNVERIFIED] package of Error in 3.x
import com.networknt.schema.InputFormat;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * JSON Schema (2020-12) loaded once from the classpath contracts; Schema instances are thread-safe.
 */
public final class ContractSchema {

    public static final ContractSchema SCENARIO_CATALOG =
            new ContractSchema("/contracts/scenario-catalog.schema.json");

    public static final ContractSchema RUN_RECORD =
            new ContractSchema("/contracts/run-record.schema.json");

    private final Schema schema;

    private ContractSchema(String resource) {
        try (InputStream in = ContractSchema.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IllegalStateException("missing contract resource: " + resource);
            }

            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);

            SchemaRegistry registry =
                    SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12);

            this.schema = registry.getSchema(text, InputFormat.JSON);
        } catch (IOException e) {
            throw new IllegalStateException("cannot read contract: " + resource, e);
        }
    }

    // ---------------------------------------------------------------------
    // Validation
    // ---------------------------------------------------------------------

    /**
     * Validates a JSON document. Fail-closed: any library failure is reported as a problem.
     *
     * @return problem messages; empty when valid
     */
    public List<String> validate(String json) {
        try {
            return schema.validate(json, InputFormat.JSON, executionContext -> {
                        // format keyword is annotation-only since 2019-09 unless enabled
                        executionContext.executionConfig(c -> c.formatAssertionsEnabled(true));
                    })
                    .stream()
                    .map(Error::getMessage) // [UNVERIFIED] accessor name
                    .toList();
        } catch (RuntimeException e) {
            return List.of("unprocessable document: " + e.getClass().getSimpleName());
        }
    }
}
