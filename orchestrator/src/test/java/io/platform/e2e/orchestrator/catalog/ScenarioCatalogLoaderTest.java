package io.platform.e2e.orchestrator.catalog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;

import org.junit.jupiter.api.Test;

class ScenarioCatalogLoaderTest {

    private static final Path SHIPPED = Path.of("../contracts/scenario-catalog.json");

    // ---------------------------------------------------------------------
    // Fixtures
    // ---------------------------------------------------------------------

    private static byte[] bytes(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    private static String scenario(String id, String envs, boolean approval) {
        return """
                {"id":"%s",
                 "title":"t",
                 "environments":[%s],
                 "approvalRequired":%s,
                 "maxDurationSeconds":60,
                 "expect":{"pass":["V1"],"fail":[]}}"""
                .formatted(id, envs, approval);
    }

    private static byte[] catalog(String... scenarios) {
        return bytes(
                "{\"schemaVersion\":1,\"scenarios\":["
                        + String.join(",", scenarios)
                        + "]}");
    }

    // ---------------------------------------------------------------------
    // Tests
    // ---------------------------------------------------------------------

    @Test
    void loadsShippedCatalogAndHashesRawBytes() throws Exception {
        StaticScenarioCatalog c = ScenarioCatalogLoader.load(SHIPPED);

        assertTrue(c.find("detection-stopped").isPresent());
        assertTrue(c.find("not-a-scenario").isEmpty());

        String expected = HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256")
                        .digest(Files.readAllBytes(SHIPPED)));
        assertEquals(expected, c.sha256());
    }

    @Test
    void rejectsAwsScenarioWithoutApproval() {
        assertThrows(
                CatalogLoadException.class,
                () -> ScenarioCatalogLoader.parse(
                        catalog(scenario("aws-no-gate", "\"aws\"", false))));
    }

    @Test
    void rejectsMalformedJson() {
        assertThrows(
                CatalogLoadException.class,
                () -> ScenarioCatalogLoader.parse(bytes("{\"schemaVersion\":1,")));
    }

    @Test
    void rejectsDuplicateScenarioIds() {
        byte[] dup = catalog(
                scenario("same-id", "\"compose\"", false),
                scenario("same-id", "\"k8s\"", false));

        assertThrows(CatalogLoadException.class, () -> ScenarioCatalogLoader.parse(dup));
    }
}
