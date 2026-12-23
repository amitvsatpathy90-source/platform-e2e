package io.platform.e2e.orchestrator.runrecord;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.platform.e2e.orchestrator.catalog.Environment;

import java.util.List;

import org.junit.jupiter.api.Test;

class RunRecordTest {

    private final RunEntry e0 = RunEntry.append(null, 1L, "run.started", "ok");
    private final RunEntry e1 = RunEntry.append(e0, 2L, "run.done", "ok");

    // ---------------------------------------------------------------------
    // Fixtures
    // ---------------------------------------------------------------------

    private static RunRecord withEntries(List<RunEntry> entries) {
        return new RunRecord(
                "r",
                "detection-stopped",
                Environment.COMPOSE,
                "a".repeat(64),
                null,
                null,
                RunStatus.RUNNING,
                1L,
                null,
                List.of(),
                null,
                entries);
    }

    // ---------------------------------------------------------------------
    // Tests
    // ---------------------------------------------------------------------

    @Test
    void forgedPayloadBreaksChain() {
        RunEntry forged = new RunEntry(
                e1.seq(),
                e1.atEpochMs(),
                e1.type(),
                "forged",
                e1.prevHash(),
                e1.hash());

        List<RunEntry> original = List.of(e0, e1);
        List<RunEntry> tampered = List.of(e0, forged);

        assertTrue(RunEntry.verify(original));
        assertFalse(RunEntry.verify(tampered));

        assertThrows(IllegalArgumentException.class, () -> withEntries(tampered));
    }

    @Test
    void reorderedEntriesBreakChain() {
        assertFalse(RunEntry.verify(List.of(e1, e0)));
    }
}
