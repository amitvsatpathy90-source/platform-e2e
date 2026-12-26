package io.platform.e2e.orchestrator.runstore;

import io.platform.e2e.orchestrator.runrecord.RunEntry;
import tools.jackson.databind.json.JsonMapper;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * JSON mapping for log lines and the run header.
 */
final class RunEntryCodec {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private RunEntryCodec() {
    }

    /**
     * Encodes one entry as one newline-terminated line.
     */
    static String toLine(RunEntry e) {

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("seq", e.seq());
        m.put("atEpochMs", e.atEpochMs());
        m.put("type", e.type());
        m.put("payload", e.payload());
        m.put("prevHash", e.prevHash());
        m.put("hash", e.hash());

        return MAPPER.writeValueAsString(m) + "\n"; // JSON escapes embedded newlines
    }

    /**
     * Decodes one log line.
     */
    static RunEntry parse(String line) {

        Map<?, ?> m = MAPPER.readValue(line, Map.class);

        return new RunEntry(
                ((Number) m.get("seq")).longValue(),
                ((Number) m.get("atEpochMs")).longValue(),
                (String) m.get("type"),
                (String) m.get("payload"),
                (String) m.get("prevHash"),
                (String) m.get("hash")
        );
    }

    /**
     * Builds the run.started payload.
     */
    static String startedPayload(NewRun run) {

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("scenarioId", run.scenarioId());
        m.put("environment", run.environment().wire());
        m.put("catalogSha256", run.catalogSha256());
        m.put("contextSha256", run.contextSha256());
        m.put("approvalId", run.approvalId());

        return MAPPER.writeValueAsString(m);
    }

    /**
     * Reads the run.started payload.
     */
    static Map<?, ?> header(String payload) {

        return MAPPER.readValue(payload, Map.class);
    }
}
