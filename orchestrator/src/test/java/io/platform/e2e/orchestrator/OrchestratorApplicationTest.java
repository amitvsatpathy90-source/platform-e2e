package io.platform.e2e.orchestrator;

import io.platform.e2e.orchestrator.catalog.Environment;
import io.platform.e2e.orchestrator.catalog.ScenarioCatalog;
import io.platform.e2e.orchestrator.catalog.ScenarioCatalogLoader;
import io.platform.e2e.orchestrator.runner.ScenarioRejectedException;
import io.platform.e2e.orchestrator.runner.ScenarioRunner;
import io.platform.e2e.orchestrator.runner.StartRequest;
import io.platform.e2e.orchestrator.runrecord.RunStatus;
import io.platform.e2e.orchestrator.runstore.FileRunStore;
import io.platform.e2e.orchestrator.runstore.NewRun;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Wiring, fail-closed defaults and store lifecycle of the composition root.
 */
class OrchestratorApplicationTest {

    @TempDir
    Path dir;

    /**
     * Starts the real application against the temp store.
     */
    private ConfigurableApplicationContext start() {

        String storeDirArg = "--orchestrator.store-dir=" + dir.toAbsolutePath();

        SpringApplicationBuilder builder = new SpringApplicationBuilder(OrchestratorApplication.class);

        return builder.run(storeDirArg);
    }

    @Test
    void contextStartsWithBundledCatalog() {

        Path catalogPath = Path.of("../contracts/scenario-catalog.json");
        var expected = ScenarioCatalogLoader.load(catalogPath);

        try (var context = start()) {

            ScenarioCatalog actual = context.getBean(ScenarioCatalog.class);

            // Packaged catalog matches the repo contract file byte-for-byte.
            assertEquals(expected.sha256(), actual.sha256());

            String loggerFactoryName = LoggerFactory.getILoggerFactory()
                    .getClass()
                    .getName();

            // SLF4J is bound to Logback rather than falling back to a no-op logger.
            assertTrue(loggerFactoryName.startsWith("ch.qos.logback"));
        }
    }

    @Test
    void startIsRejectedAndNothingPersistedWithoutTargetVerifier() throws IOException {

        try (var context = start()) {

            var runner = context.getBean(ScenarioRunner.class);
            var request = new StartRequest(
                    "backend-stall",
                    Environment.COMPOSE,
                    null // needs no approval
            );

            // Default wiring fails closed when no real target verifier is configured.
            var rejected = assertThrows(
                    ScenarioRejectedException.class,
                    () -> runner.start(request)
            );

            // Rejection reason tells the caller that target verification is missing.
            assertTrue(rejected.getMessage().contains("no target verifier"));

            Path runsDir = dir.resolve("runs");

            try (Stream<Path> runs = Files.list(runsDir)) {

                // Rejected starts leave no partial run files on disk.
                assertEquals(0, runs.count());
            }
        }
    }

    @Test
    void missingStoreDirFailsStartup() {

        SpringApplicationBuilder app = new SpringApplicationBuilder(
                OrchestratorApplication.class
        );

        // Boot aborts immediately when orchestrator.store-dir is omitted.
        var failure = assertThrows(RuntimeException.class, app::run);

        // Validation explains that the store directory must be an absolute path.
        assertCause(failure, "must be an absolute path");
    }

    @Test
    void secondContextOnSameStoreFailsStartup() {

        try (var first = start()) {

            // A second app instance cannot attach while the first holds the lock.
            var failure = assertThrows(RuntimeException.class, this::start);

            // Failure chain points directly to the active store lock conflict.
            assertCause(failure, "locked by another instance");
        }
    }

    @Test
    void unfinishedRunIsOrphanedOnContextStart() {

        String runId = UUID.randomUUID().toString();
        Clock clock = Clock.systemUTC();

        NewRun unfinished = new NewRun(
                runId,
                "backend-stall",
                Environment.COMPOSE,
                "0".repeat(64),
                null,
                null,
                clock.millis()
        );

        try (var store = FileRunStore.open(dir, clock)) {
            store.begin(unfinished);
        }

        try (var context = start()) {

            ScenarioRunner runner = context.getBean(ScenarioRunner.class);

            // Runs left active before a restart are marked orphaned during boot recovery.
            assertEquals(RunStatus.ORPHANED, runner.status(runId));
        }
    }

    /** Closing the context releases the store's file lock. */
    @Test
    void contextCloseReleasesStoreLock() {

        start().close();

        // reopen needs a free lock
        assertDoesNotThrow(() -> FileRunStore.open(dir, Clock.systemUTC()).close());
    }

    /**
     * Asserts that some cause in the chain carries the text.
     */
    private static void assertCause(Throwable failure, String text) {

        for (Throwable t = failure; t != null; t = t.getCause()) {

            if (String.valueOf(t.getMessage()).contains(text)) {
                return;
            }
        }

        throw new AssertionError("no cause containing: " + text, failure);
    }
}
