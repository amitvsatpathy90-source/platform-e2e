package io.platform.e2e.orchestrator.runrecord;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Hash-chained run-record entry. Tamper-evident only; not signed.
 */
public record RunEntry(
        long seq,
        long atEpochMs,
        String type,
        String payload,
        String prevHash,
        String hash) {

    public static final String GENESIS = "0".repeat(64);

    private static final Pattern ENTRY_TYPE = Pattern.compile("^[a-z][a-z0-9_.-]*$");

    public RunEntry {
        if (!ENTRY_TYPE.matcher(type).matches()) {
            throw new IllegalArgumentException("bad entry type: " + type);
        }
    }

    // ---------------------------------------------------------------------
    // Appending
    // ---------------------------------------------------------------------

    /**
     * Appends after {@code prev} (null for the first entry).
     */
    public static RunEntry append(RunEntry prev, long atEpochMs, String type, String payload) {

        long seq = (prev == null) ? 0 : prev.seq() + 1;

        String prevHash = (prev == null) ? GENESIS : prev.hash();

        return new RunEntry(
                seq,
                atEpochMs,
                type,
                payload,
                prevHash,
                digest(prevHash, seq, atEpochMs, type, payload));
    }

    // ---------------------------------------------------------------------
    // Verification
    // ---------------------------------------------------------------------

    /**
     * @return true if seq, links and hashes are all consistent
     */
    public static boolean verify(List<RunEntry> entries) {

        String expectedPrev = GENESIS;

        for (int i = 0; i < entries.size(); i++) {
            RunEntry entry = entries.get(i);

            boolean ok =
                    entry.seq() == i
                            && entry.prevHash().equals(expectedPrev)
                            && entry.hash().equals(digest(
                            entry.prevHash(),
                            entry.seq(),
                            entry.atEpochMs(),
                            entry.type(),
                            entry.payload()));

            if (!ok) {
                return false;
            }

            expectedPrev = entry.hash();
        }

        return true;
    }

    // ---------------------------------------------------------------------
    // Hashing
    // ---------------------------------------------------------------------

    private static String digest(
            String prevHash, long seq, long at, String type, String payload) {

        // payload last: it is the only variable-length component
        String in = String.join(
                "\n",
                prevHash,
                Long.toString(seq),
                Long.toString(at),
                type,
                payload);

        try {
            byte[] d = MessageDigest.getInstance("SHA-256")
                    .digest(in.getBytes(StandardCharsets.UTF_8));

            return HexFormat.of().formatHex(d);

        } catch (NoSuchAlgorithmException e) {

            throw new IllegalArgumentException(e);
        }
    }
}
