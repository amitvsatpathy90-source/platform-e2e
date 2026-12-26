package io.platform.e2e.orchestrator.contract;

import static java.util.stream.Collectors.joining;
import static java.util.stream.Collectors.toCollection;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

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

        RunEntry previous = null;

        long atEpochMs = 1_000L;
        String type = "run.started";
        String payload = "ok";

        return RunEntry.append(previous, atEpochMs, type, payload);
    }

    private static RunRecord runRecord() {
        long startedAtMs = 1_000L;
        long finishedAtMs = 2_000L;

        RunEntry e0 = e0();
        RunEntry e1 = RunEntry.append(e0, finishedAtMs, "verify.done", "ok");

        return new RunRecord(
                UUID.randomUUID().toString(), // runId
                "detection-stopped", // scenario
                Environment.AWS, // environment
                "a".repeat(64), // catalogHash
                null, // null context artifact for test
                UUID.randomUUID().toString(), // approvalId
                RunStatus.PASSED, // status
                startedAtMs, // startedAtEpochMs
                finishedAtMs, // finishedAtEpochMs
                List.of(new RunRecord.VerifyResult("V3", false)), // verifyResults
                null, // null evidence manifest for testing
                List.of(e0, e1)); // entries
    }

    // ---------------------------------------------------------------------
    // Hand-written serialiser
    // ---------------------------------------------------------------------

    /**
     * Accessor names must exist and the output must satisfy the schema.
     */
    private static String toJson(RunRecord r) {

        String entries = r.entries().stream()
                .map(ContractSchemaTest::entryJson)
                .collect(joining(","));

        String verify = r.verify().stream()
                .map(ContractSchemaTest::verifyJson)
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
                        r.runId(), // runId
                        r.scenarioId(), // scenarioId
                        r.environment().wire(), // environment
                        r.catalogSha256(), // catalogSha256
                        approval, // approvalId
                        r.status(), // status
                        r.startedAtEpochMs(), // startedAtEpochMs
                        r.endedAtEpochMs(), // endedAtEpochMs
                        verify, // verify
                        entries); // entries
    }

    private static String entryJson(RunEntry e) {

        return """
                {"seq":%d,"atEpochMs":%d,"type":"%s","payload":"%s","prevHash":"%s","hash":"%s"}"""
                .formatted(
                        e.seq(), // seq
                        e.atEpochMs(), // atEpochMs
                        e.type(), // type
                        e.payload(), // payload
                        e.prevHash(), // prevHash
                        e.hash()); // hash
    }

    private static String verifyJson(RunRecord.VerifyResult v) {

        return """
                {"id":"%s","passed":%s}"""
                .formatted(
                        v.id(), // id
                        v.passed()); // passed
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

    private static Set<String> components(Class<?> contractRecord) {

        return Arrays.stream(contractRecord.getRecordComponents())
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

        String json = toJson(r);
        String validHash = r.entries().get(1).hash(); // second entry (index 1)
        String broken = json.replace(validHash, "xyz");

        assertFalse(ContractSchema.RUN_RECORD.validate(broken).isEmpty());
    }

    @Test
    void javaRecordsMatchRunRecordSchema() throws Exception {

        // load schema contract
        Path schemaPath = Path.of("../contracts/run-record.schema.json");
        String schemaJson = Files.readString(schemaPath);
        Map<String, Object> schema = obj(MAPPER.readValue(schemaJson, Map.class));

        // top level RunRecord fields
        Set<String> top = props(schema);
        top.remove("schemaVersion"); // constant, not a record component

        assertEquals(top, components(RunRecord.class));

        // entry fields under $defs.entry
        Map<String, Object> defs = obj(schema.get("$defs"));
        Map<String, Object> entrySchema = obj(defs.get("entry"));

        assertEquals(props(entrySchema), components(RunEntry.class));

        // verify item fields under properties.verify.items
        Map<String, Object> properties = obj(schema.get("properties"));
        Map<String, Object> verify = obj(properties.get("verify"));
        Map<String, Object> verifyItem = obj(verify.get("items"));

        assertEquals(props(verifyItem), components(RunRecord.VerifyResult.class));
    }

    // Pins formatAssertionsEnabled(true): 2020-12 treats `format` as annotation-only,
    @Test
    void runRecordWithNonUuidRunIdIsInvalid() {

        // build a valid record and corrupt its runId
        RunRecord r = runRecord();
        String broken = toJson(r).replace(r.runId(), "not-a-uuid");

        // validate against the contract schema
        var errors = ContractSchema.RUN_RECORD.validate(broken);

        assertFalse(errors.isEmpty());
    }
}
