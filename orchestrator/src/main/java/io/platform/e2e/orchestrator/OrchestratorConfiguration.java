package io.platform.e2e.orchestrator;

import io.platform.e2e.orchestrator.catalog.ScenarioCatalog;
import io.platform.e2e.orchestrator.catalog.ScenarioCatalogLoader;
import io.platform.e2e.orchestrator.runner.GuardedScenarioRunner;
import io.platform.e2e.orchestrator.runner.RunExecutor;
import io.platform.e2e.orchestrator.runner.ScenarioRunner;
import io.platform.e2e.orchestrator.runner.TargetVerifier;
import io.platform.e2e.orchestrator.runstore.FileRunStore;
import io.platform.e2e.orchestrator.runstore.RunStore;

import java.nio.file.Path;
import java.time.Clock;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Composition root: the only place implementations are chosen.
 */
@Configuration(proxyBeanMethods = false)
class OrchestratorConfiguration {

    /**
     * @return UTC clock for timestamps and approval expiry
     */
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    /**
     * @return the bundled allow-list; not overridable by configuration
     */
    @Bean
    ScenarioCatalog scenarioCatalog() {
        return ScenarioCatalogLoader.loadBundled();
    }

    /**
     * Opens the store, which recovers unfinished runs. Spring closes it on shutdown.
     *
     * @return the single-writer run store
     */
    @Bean
    FileRunStore runStore(OrchestratorProperties properties, Clock clock) {

        return FileRunStore.open(Path.of(properties.storeDir()), clock);
    }

    /**
     * @return verifier that rejects every environment
     */
    @Bean
    TargetVerifier targetVerifier() {
        return new RejectingTargetVerifier();
    }

    /**
     * @return executor that refuses to run
     */
    @Bean
    RunExecutor runExecutor() {
        return new UnavailableRunExecutor();
    }

    /**
     * @return the only start path for scenario runs
     */
    @Bean
    ScenarioRunner scenarioRunner(ScenarioCatalog catalog,
                                  TargetVerifier verifier,
                                  RunStore store,
                                  RunExecutor executor,
                                  Clock clock) {

        return new GuardedScenarioRunner(catalog, verifier, store, executor, clock);
    }
}
