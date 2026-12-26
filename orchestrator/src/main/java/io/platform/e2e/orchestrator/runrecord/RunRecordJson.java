package io.platform.e2e.orchestrator.runrecord;

import java.util.LinkedHashMap;
import java.util.Map;

import tools.jackson.databind.json.JsonMapper;

/**
 * Serialises a RunRecord to the shape of contracts/run-record.schema.json.
 */
public final class RunRecordJson {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private RunRecordJson() {
    }

    /**
     * @return schema-conformant JSON; Jackson handles string escaping
     */
    public static String toJson(RunRecord r) {

        Map<String, Object> m = new LinkedHashMap<>();

        m.put("schemaVersion", 1);
        m.put("runId", r.runId());
        m.put("scenarioId", r.scenarioId());
        m.put("environment", r.environment().wire());
        m.put("catalogSha256", r.catalogSha256());
        m.put("contextSha256", r.contextSha256());
        m.put("approvalId", r.approvalId());
        m.put("status", r.status().name());
        m.put("startedAtEpochMs", r.startedAtEpochMs());
        m.put("endedAtEpochMs", r.endedAtEpochMs());

        m.put("verify", r.verify().stream().map(v -> {

            Map<String, Object> x = new LinkedHashMap<>();
            x.put("id", v.id());
            x.put("passed", v.passed());
            return x;

        }).toList());

        m.put("evidenceManifestSha256", r.evidenceManifestSha256());

        m.put("entries", r.entries().stream().map(e -> {

            Map<String, Object> x = new LinkedHashMap<>();
            x.put("seq", e.seq());
            x.put("atEpochMs", e.atEpochMs());
            x.put("type", e.type());
            x.put("payload", e.payload());
            x.put("prevHash", e.prevHash());
            x.put("hash", e.hash());
            return x;

        }).toList());

        return MAPPER.writeValueAsString(m);
    }
}
