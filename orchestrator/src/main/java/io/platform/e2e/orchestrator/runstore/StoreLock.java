package io.platform.e2e.orchestrator.runstore;

import io.platform.e2e.orchestrator.runstore.RunStoreException;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * Exclusive lock that enforces a single writer.
 */
final class StoreLock implements AutoCloseable {

    private static final String LOCK_FILE_NAME = "store.lock";

    private final FileChannel channel;

    private final FileLock lock;

    private StoreLock(FileChannel channel, FileLock lock) {

        this.channel = channel;
        this.lock = lock;
    }

    /**
     * Takes the lock or fails immediately.
     */
    static StoreLock acquire(Path root) throws IOException {

        Path lockFile = root.resolve(LOCK_FILE_NAME);

        FileChannel channel = FileChannel.open(
                lockFile,
                StandardOpenOption.CREATE,
                StandardOpenOption.WRITE
        );

        FileLock lock = tryLockInThisJvm(channel);
       
        if (lock == null) {

            closeQuietly(channel);

            throw new RunStoreException("store is locked by another instance: " + root);
        }

        return new StoreLock(channel, lock);
    }

    /**
     * Attempts a non-blocking lock, returning {@code null} if one is already held
     */
    private static FileLock tryLockInThisJvm(FileChannel channel) throws IOException {

        try {
            return channel.tryLock();

        } catch (OverlappingFileLockException e) {

            return null; // held by this JVM
        }
    }

    @Override
    public void close() {

        try {
            lock.release();

            channel.close();

        } catch (IOException e) {
            // process exit releases the lock anyway
        }
    }

    /**
     * Closes a channel, ignoring failures that cannot be usefully handled.
     */
    private static void closeQuietly(FileChannel channel) {
        try {
            channel.close();
        } catch (IOException e) {
            // Best effort.
        }
    }
}
