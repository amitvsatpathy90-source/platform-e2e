package io.platform.e2e.orchestrator.catalog;

import java.util.List;

/**
 * Catalog could not be loaded; the runner must not start with a partial catalog.
 */
public final class CatalogLoadException extends RuntimeException {

    private final List<String> problems;

    public CatalogLoadException(String message, List<String> problems) {

        super(message + ": " + problems);

        this.problems = List.copyOf(problems);
    }

    public List<String> problems() {
        return problems;
    }
}
