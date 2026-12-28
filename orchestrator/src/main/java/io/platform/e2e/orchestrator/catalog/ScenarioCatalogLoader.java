package io.platform.e2e.orchestrator.catalog;

import io.platform.e2e.orchestrator.contract.ContractSchema;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import tools.jackson.databind.json.JsonMapper;

/**
 * Loads the scenario catalog: size cap, strict UTF-8, schema validation,
 * then mapping. Fail-closed.
 */
public final class ScenarioCatalogLoader {

    /**
     * The catalog is a small trusted file.
     */
    private static final long MAX_BYTES = 1L << 20;

    private static final String BUNDLED = "/contracts/scenario-catalog.json";

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private ScenarioCatalogLoader() {
    }

    /**
     * @throws CatalogLoadException on any read, schema or invariant failure
     */
    public static StaticScenarioCatalog load(Path file) {

        try {
            if (Files.size(file) > MAX_BYTES) {

                throw new CatalogLoadException("catalog too large", List.of(file.toString()));
            }

            return parse(Files.readAllBytes(file));

        } catch (IOException e) {

            throw new CatalogLoadException("catalog unreadable", List.of(String.valueOf(e.getMessage())));
        }
    }

    /**
     * Loads the catalog packaged with the application.
     *
     * @throws CatalogLoadException if it is missing, oversized or invalid
     */
    public static StaticScenarioCatalog loadBundled() {

        try (InputStream in = ScenarioCatalogLoader.class.getResourceAsStream(BUNDLED)) {

            if (in == null) throw new CatalogLoadException("catalog missing", List.of(BUNDLED));

            byte[] raw = in.readNBytes((int) MAX_BYTES + 1); // one extra byte detects oversize

            if (raw.length > MAX_BYTES) throw new CatalogLoadException("catalog too large", List.of(BUNDLED));

            return parse(raw);

        } catch (IOException e) {

            throw new CatalogLoadException("catalog unreadable", List.of(String.valueOf(e.getMessage())));
        }
    }

    static StaticScenarioCatalog parse(byte[] raw) {

        String json = decodeStrict(raw);

        List<String> problems = ContractSchema.SCENARIO_CATALOG.validate(json);

        if (!problems.isEmpty()) {

            throw new CatalogLoadException("catalog violates schema", problems);
        }

        try {
            Map<String, Object> root = obj(MAPPER.readValue(json, Map.class));

            List<Scenario> scenarios = list(root.get("scenarios")).stream()
                    .map(o -> toScenario(obj(o)))
                    .toList();

            // Hash over raw bytes, not re-serialised JSON.
            return new StaticScenarioCatalog(scenarios, sha256(raw));

        } catch (IllegalArgumentException e) {

            // Scenario invariants, duplicate ids, unknown environment.
            throw new CatalogLoadException("catalog invariant violated", List.of(e.getMessage()));
        }
    }

    // ---------------------------------------------------------------------
    // Mapping
    // ---------------------------------------------------------------------

    private static Scenario toScenario(Map<String, Object> m) {

        Map<String, Object> expect = obj(m.get("expect"));

        Set<Environment> environments = new HashSet<>();

        for (Object e : list(m.get("environments"))) {

            environments.add(Environment.fromWire((String) e));
        }

        return new Scenario(
                (String) m.get("id"),
                (String) m.get("title"),
                environments,
                (Boolean) m.get("approvalRequired"),
                Duration.ofSeconds(((Number) m.get("maxDurationSeconds")).longValue()),
                strings(expect.get("pass")),
                strings(expect.get("fail")));
    }

    // ---------------------------------------------------------------------
    // Decoding / hashing
    // ---------------------------------------------------------------------

    private static String decodeStrict(byte[] raw) {

        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(raw))
                    .toString();

        } catch (CharacterCodingException e) {

            throw new CatalogLoadException("catalog is not valid UTF-8", List.of(e.getMessage()));
        }
    }

    private static String sha256(byte[] raw) {

        try {
            return java.util.HexFormat.of()
                    .formatHex(MessageDigest.getInstance("SHA-256").digest(raw));

        } catch (NoSuchAlgorithmException e) {

            throw new IllegalStateException(e);
        }
    }

    // ---------------------------------------------------------------------
    // Untyped-JSON helpers
    // ---------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    private static Map<String, Object> obj(Object o) {
        return (Map<String, Object>) o;
    }

    @SuppressWarnings("unchecked")
    private static List<Object> list(Object o) {
        return (List<Object>) o;
    }

    private static Set<String> strings(Object o) {

        Set<String> out = new HashSet<>();

        for (Object s : list(o)) {

            out.add((String) s);
        }
        return out;
    }
}
