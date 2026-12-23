package io.platform.e2e.orchestrator.contract;

import static java.util.stream.Collectors.joining;
import static java.util.stream.Collectors.toCollection;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.platform.e2e.orchestrator.catalog.Environment;
import io.platform.e2e.orchestrator.runrecord.RunEntry;
import io.platform.e2e.orchestrator.runrecord.RunRecord;
import io.platform.e2e.orchestrator.runrecord.RunStatus;

import java.lang.reflect.RecordComponent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class ContractSchemaTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    // ---------------------------------------------------------------------
    // Fixtures
    // ---------------------------------------------------------------------

    private static RunEntry e0() {
        return RunEntry.append(null, 1_000L, "run.started", "ok");
    }

    private static RunRecord runRecord() {
        RunEntry e0 = e0();
        RunEntry e1 = RunEntry.append(e0, 2_000L, "verify.done", "ok");

        return new RunRecord(
                UUID.randomUUID().toString(),
                "detection-stopped",
                Environment.AWS,
                "a".repeat(64),
                null,
                UUID.randomUUID().toString(),
                RunStatus.PASSED,
                1_000L,
                2_000L,
                List.of(new RunRecord.VerifyResult("V3", false)),
                null,
                List.of(e0, e1));
    }

    // ---------------------------------------------------------------------
    // Hand-written serialiser
    // ---------------------------------------------------------------------

    /**
     * Accessor names must exist and the output must satisfy the schema.
     */
    private static String toJson(RunRecord r) {
        String entries = r.entries().stream()
                .map(e -> """
                        {"seq":%d,"atEpochMs":%d,"type":"%s","payload":"%s","prevHash":"%s","hash":"%s"}"""
                        .formatted(
                                e.seq(),
                                e.atEpochMs(),
                                e.type(),
                                e.payload(),
                                e.prevHash(),
                                e.hash()))
                .collect(joining(","));

        String verify = r.verify().stream()
                .map(v -> "{\"id\":\"%s\",\"passed\":%s}"
                        .formatted(v.id(), v.passed()))
                .collect(joining(","));

        String approval = (r.approvalId() == null)
                ? "null"
                : "\"" + r.approvalId() + "\"";

        return """
                {"schemaVersion":1,
                 "runId":"%s",
                 "scenarioId":"%s",
                 "environment":"%s",
                 "catalogSha256":"%s",
                 "contextSha256":null,
                 "approvalId":%s,
                 "status":"%s",
                 "startedAtEpochMs":%d,
                 "endedAtEpochMs":%s,
                 "verify":[%s],
                 "evidenceManifestSha256":null,
                 "entries":[%s]}"""
                .formatted(
                        r.runId(),
                        r.scenarioId(),
                        r.environment().wire(),
                        r.catalogSha256(),
                        approval,
                        r.status(),
                        r.startedAtEpochMs(),
                        r.endedAtEpochMs(),
                        verify,
                        entries);
    }

    // ---------------------------------------------------------------------
    // Schema helpers
    // ---------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    private static Map<String, Object> obj(Object o) {
        return (Map<String, Object>) o;
    }

    private static Set<String> props(Map<String, Object> node) {
        return new TreeSet<>(obj(node.get("properties")).keySet());
    }

    private static Set<String> components(Class<?> record) {
        return Arrays.stream(record.getRecordComponents())
                .map(RecordComponent::getName)
                .collect(toCollection(TreeSet::new));
    }

    // ---------------------------------------------------------------------
    // Catalog schema tests
    // ---------------------------------------------------------------------

    @Test
    void shippedCatalogIsValid() throws Exception {
        String json = Files.readString(Path.of("../contracts/scenario-catalog.json"));
        assertEquals(List.of(), ContractSchema.SCENARIO_CATALOG.validate(json));
    }

    @Test
    void awsScenarioWithoutApprovalIsInvalid() {
        String json = """
                {"schemaVersion":1,
                 "scenarios":[{
                   "id":"aws-no-gate",
                   "title":"t",
                   "environments":["aws"],
                   "approvalRequired":false,
                   "maxDurationSeconds":60,
                   "expect":{"pass":[],"fail":[]}
                 }]}""";
        assertFalse(ContractSchema.SCENARIO_CATALOG.validate(json).isEmpty());
    }

    @Test
    void unknownFieldIsInvalid() {
        String json = """
                {"schemaVersion":1,
                 "extra":true,
                 "scenarios":[{
                   "id":"abc",
                   "title":"t",
                   "environments":["compose"],
                   "approvalRequired":false,
                   "maxDurationSeconds":60,
                   "expect":{"pass":[],"fail":[]}
                 }]}""";
        assertFalse(ContractSchema.SCENARIO_CATALOG.validate(json).isEmpty());
    }

    // ---------------------------------------------------------------------
    // Run-record schema tests
    // ---------------------------------------------------------------------

    @Test
    void runRecordBuiltFromJavaIsValid() {
        assertEquals(List.of(), ContractSchema.RUN_RECORD.validate(toJson(runRecord())));
    }

    @Test
    void runRecordWithMalformedHashIsInvalid() {
        RunRecord r = runRecord();
        String broken = toJson(r).replace(r.entries().get(1).hash(), "xyz");
        assertFalse(ContractSchema.RUN_RECORD.validate(broken).isEmpty());
    }

    @Test
    void javaRecordsMatchRunRecordSchema() throws Exception {
        Map<String, Object> schema = obj(
                MAPPER.readValue(
                        Files.readString(Path.of("../contracts/run-record.schema.json")),
                        Map.class));

        Set<String> top = props(schema);
        top.remove("schemaVersion"); // constant, not a record component
        assertEquals(top, components(RunRecord.class));

        Map<String, Object> entrySchema =
                obj(obj(schema.get("$defs")).get("entry"));
        assertEquals(props(entrySchema), components(RunEntry.class));

        Map<String, Object> verifyItem = obj(
                obj(obj(schema.get("properties")).get("verify")).get("items"));
        assertEquals(props(verifyItem), components(RunRecord.VerifyResult.class));
    }

    // Pins formatAssertionsEnabled(true): 2020-12 treats `format` as annotation-only,
    @Test
    void runRecordWithNonUuidRunIdIsInvalid() {
        RunRecord r = runRecord();
        assertFalse(ContractSchema.RUN_RECORD.validate(toJson(r).replace(r.runId(), "not-a-uuid")).isEmpty());
    }
}
