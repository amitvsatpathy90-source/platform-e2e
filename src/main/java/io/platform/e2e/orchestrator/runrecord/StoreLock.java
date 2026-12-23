package io.platform.e2e.orchestrator.runrecord;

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
        FileChannel channel = FileChannel.open(
                root.resolve("store.lock"),
                StandardOpenOption.CREATE,
                StandardOpenOption.WRITE);
        FileLock lock;

        try {
            lock = channel.tryLock();
        } catch (OverlappingFileLockException e) { // held by this JVM
            lock = null;
        }

        if (lock == null) {
            channel.close();
            throw new RunStoreException("store is locked by another instance: " + root);
        }

        return new StoreLock(channel, lock);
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
}
