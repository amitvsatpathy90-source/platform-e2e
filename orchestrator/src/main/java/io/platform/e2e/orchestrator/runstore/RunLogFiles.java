package io.platform.e2e.orchestrator.runstore;

import io.platform.e2e.orchestrator.runrecord.RunEntry;
import io.platform.e2e.orchestrator.runstore.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Hash-chained log files, one per run.
 */
final class RunLogFiles {

    private static final String SUFFIX = ".jsonl";

    private final Path dir;
    private final DurableFiles files;
    private final Map<String, RunEntry> tails = new HashMap<>();

    RunLogFiles(Path root, DurableFiles files) throws IOException {

        this.dir = Files.createDirectories(root.resolve("runs"));

        this.files = files;
    }

    boolean exists(String runId) {
        return Files.exists(path(runId));
    }

    /**
     * Writes the first entry of a new run.
     */
    void create(String runId, long atEpochMs, String payload) {

        RunEntry first = RunEntry.append(null, atEpochMs, "run.started", payload);

        files.create(path(runId), RunEntryCodec.toLine(first));

        tails.put(runId, first);
    }

    /**
     * Chains and writes the next entry.
     */
    void append(String runId, long atEpochMs, String type, String payload) {

        RunEntry next = RunEntry.append(tail(runId), atEpochMs, type, payload);

        files.append(path(runId), RunEntryCodec.toLine(next));

        tails.put(runId, next);
    }

    /**
     * Reads and verifies the whole chain.
     */
    List<RunEntry> read(String runId) {

        Path file = path(runId);

        try {
            List<RunEntry> out = new ArrayList<>();

            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {

                out.add(RunEntryCodec.parse(line));
            }

            if (out.isEmpty() || !RunEntry.verify(out)) {

                throw new RunStoreCorruptException(runId, "hash chain invalid or empty");
            }
            return out;

        } catch (NoSuchFileException e) {

            throw new RunStoreException("unknown run: " + runId, e);

        } catch (IOException e) {

            throw new RunStoreException("cannot read run " + runId, e);

        } catch (RunStoreException e) {

            throw e;

        } catch (RuntimeException e) {

            throw new RunStoreCorruptException(runId, "unparseable entry: " + e.getClass().getSimpleName());
        }
    }

    /**
     * Repairs a log; deletes it if nothing was acknowledged.
     */
    boolean recover(String runId) throws IOException {

        Path file = path(runId);

        files.repairTornTail(file);

        if (Files.size(file) > 0) return true;

        Files.delete(file);

        return false;
    }

    /**
     * Lists run IDs in sorted order.
     */
    List<String> runIds() {

        try (Stream<Path> paths = Files.list(dir)) {

            return paths
                    .map(path -> path.getFileName().toString())
                    .filter(fileName -> fileName.endsWith(SUFFIX))
                    .map(RunLogFiles::stripSuffix)
                    .filter(RunStore.UUID_PATTERN.asMatchPredicate())
                    .sorted()
                    .toList();

        } catch (IOException e) {

            throw new RunStoreException("cannot list runs", e);
        }
    }

    /**
     * @return the last entry, cached after the first read
     */
    RunEntry tail(String runId) {

        RunEntry cached = tails.get(runId);

        if (cached == null) {

            cached = read(runId).getLast();

            tails.put(runId, cached);
        }
        return cached;
    }

    private Path path(String runId) {

        if (runId == null || !RunStore.UUID_PATTERN.matcher(runId).matches()) {

            throw new IllegalArgumentException("bad run id");
        }

        return dir.resolve(runId + SUFFIX);
    }

    private static String stripSuffix(String fileName) {

        return fileName.substring(0, fileName.length() - SUFFIX.length());
    }
}
