package io.platform.e2e.orchestrator.runstore;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.EnumSet;
import java.util.Set;

/**
 * Durable writes; refuses all writes after the first failure.
 */
final class DurableFiles {

    private static final byte LINE_FEED = '\n';
    private boolean hasFailed;

    /**
     * Creates a new file and syncs its directory.
     */
    void create(Path path, String text) {

        write(path, text, EnumSet.of(
                StandardOpenOption.CREATE_NEW,
                StandardOpenOption.WRITE));

        syncDirectory(path.getParent());
    }

    /**
     * Appends to a file, creating it if missing.
     */
    void append(Path path, String text) {

        write(path, text, EnumSet.of(
                StandardOpenOption.CREATE,
                StandardOpenOption.WRITE,
                StandardOpenOption.APPEND));
    }

    /**
     * Throws if an earlier write failed.
     */
    void checkWritable() {

        if (hasFailed) throw new RunStoreException("store failed an earlier write; restart to recover");
    }

    /**
     * Truncates an unterminated last line.
     */
    void repairTornTail(Path file) throws IOException {

        if (!Files.exists(file)) return;

        byte[] bytes = Files.readAllBytes(file);

        if (isTerminated(bytes)) return;

        int cutOffset = startOfLastLine(bytes);

        try (FileChannel ch = FileChannel.open(file, StandardOpenOption.WRITE)) {

            ch.truncate(cutOffset);
            ch.force(true);
        }
    }

    /**
     * True if the bytes are empty or end with a newline.
     */
    private static boolean isTerminated(byte[] bytes) {

        return bytes.length == 0 || bytes[bytes.length - 1] == LINE_FEED;
    }

    /**
     * Offset just past the last newline, or 0 if the buffer contains no newline.
     */
    private static int startOfLastLine(byte[] bytes) {

        int cut = bytes.length;

        while (cut > 0 && bytes[cut - 1] != LINE_FEED) cut--;

        return cut;
    }

    private void write(Path path, String text, Set<StandardOpenOption> options) {

        checkWritable();

        try (FileChannel ch = FileChannel.open(path, options)) {

            ByteBuffer buf = ByteBuffer.wrap(text.getBytes(StandardCharsets.UTF_8));

            while (buf.hasRemaining()) ch.write(buf);

            ch.force(true); // durable before returning

        } catch (IOException e) {

            hasFailed = true; // fail-stop until restart

            throw new RunStoreException("durable write failed: " + path.getFileName(), e);
        }
    }

    private static void syncDirectory(Path dir) {

        try (FileChannel ch = FileChannel.open(dir, StandardOpenOption.READ)) {

            ch.force(true);

        } catch (IOException | UnsupportedOperationException e) {
            // best effort; unsupported on some OSes
        }
    }
}
