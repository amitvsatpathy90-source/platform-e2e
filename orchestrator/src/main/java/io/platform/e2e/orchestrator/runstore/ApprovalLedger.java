package io.platform.e2e.orchestrator.runstore;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

/**
 * Records approval IDs so each is used once.
 */
final class ApprovalLedger {

    private static final String FILE_NAME = "approvals.log";
    private static final String COLUMN_SEPARATOR = "\t";

    private final Path file;
    private final DurableFiles files;
    private final Set<String> consumed = new HashSet<>();

    ApprovalLedger(Path root, DurableFiles files) {
        this.file = root.resolve(FILE_NAME);
        this.files = files;
    }

    /**
     * Repairs the ledger and loads used IDs.
     */
    void recover() throws IOException {
        files.repairTornTail(file);
        if (!Files.exists(file)) return;

        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            String approvalId = firstColumn(line);
            consumed.add(approvalId);
        }
    }

    /**
     * Durably marks an approval as used.
     */
    void consume(String approvalId, String runId, long atEpochMs) {

        requireValidApprovalId(approvalId);

        if (consumed.contains(approvalId)) {
            throw new ApprovalAlreadyUsedException(approvalId);
        }

        String line = String.join(COLUMN_SEPARATOR,
                approvalId, runId, Long.toString(atEpochMs)) + "\n";

        files.append(file, line);

        consumed.add(approvalId); // only after the write is durable
    }

    /**
     * Returns the first tab-separated column of a log line.
     */
    private static String firstColumn(String line) {
        return line.split(COLUMN_SEPARATOR, 2)[0];
    }

    private static void requireValidApprovalId(String approvalId) {
        if (!RunStore.UUID_PATTERN.matcher(approvalId).matches()) {
            throw new IllegalArgumentException("bad approval id");
        }
    }
}
