package art.arcane.iris.world.storage;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;

/**
 * The append-only files of one store. A file stays open while chunks are added to it, and one background pass shortly
 * afterwards forces and closes everything that was written, outside every store lock. {@link #sync()} does the same at once:
 * it is the durability barrier for saves, shutdown and pregeneration completion.
 */
public final class AppendFiles {
    public static final long DEFAULT_FLUSH_DELAY_MILLIS = 2_000L;
    private static final ScheduledThreadPoolExecutor FLUSHER = createFlusher();

    public enum Forcing { ON_SYNC, NEVER }

    private final ConcurrentHashMap<Path, OpenFile> files = new ConcurrentHashMap<>();
    private final Set<Path> directories = ConcurrentHashMap.newKeySet();
    private final ReentrantLock flushLock = new ReentrantLock();
    private final AtomicBoolean scheduled = new AtomicBoolean();
    private final Forcing forcing;
    private final long flushDelayMillis;
    private final Consumer<IOException> backgroundFailure;

    public AppendFiles(Forcing forcing, long flushDelayMillis, Consumer<IOException> backgroundFailure) {
        if (flushDelayMillis < 0L) {
            throw new IllegalArgumentException("Flush delay must not be negative.");
        }
        this.forcing = Objects.requireNonNull(forcing, "forcing");
        this.flushDelayMillis = flushDelayMillis;
        this.backgroundFailure = Objects.requireNonNull(backgroundFailure, "backgroundFailure");
    }

    /**
     * Adds a record at the end of an existing file and returns where it starts. After a failure the file holds what it held
     * before, or an {@link UncertainAppendException} says that this could not be confirmed.
     */
    public long append(Path file, ByteBuffer record, long maximumBytes) throws IOException {
        while (true) {
            OpenFile open = files.computeIfAbsent(file, OpenFile::new);
            open.lock.lock();
            try {
                if (!open.released) {
                    schedule();
                    return open.append(record, maximumBytes, forcing);
                }
            } finally {
                open.lock.unlock();
            }
        }
    }

    /** Remembers a directory whose new entries the next pass has to force. */
    public void linked(Path directory) {
        if (forcing == Forcing.NEVER || !Durability.enabled() || File.separatorChar == '\\') {
            return;
        }
        directories.add(directory);
        schedule();
    }

    /** Forces and closes everything written so far. */
    public void sync() throws IOException {
        flushLock.lock();
        try {
            IOException failure = null;
            for (OpenFile file : files.values()) {
                try {
                    release(file);
                } catch (IOException fileFailure) {
                    failure = append(failure, fileFailure);
                }
            }
            for (Path directory : directories) {
                directories.remove(directory);
                try {
                    forceDirectory(directory);
                } catch (IOException directoryFailure) {
                    failure = append(failure, directoryFailure);
                }
            }
            if (failure != null) {
                throw failure;
            }
        } finally {
            flushLock.unlock();
        }
    }

    /** Forces and closes one file. Windows refuses to replace a file that is still open. */
    public void release(Path file) throws IOException {
        flushLock.lock();
        try {
            OpenFile open = files.get(file);
            if (open != null) {
                release(open);
            }
        } finally {
            flushLock.unlock();
        }
    }

    int openFileCount() {
        return files.size();
    }

    private void release(OpenFile file) throws IOException {
        file.lock.lock();
        try {
            file.released = true;
            files.remove(file.path, file);
        } finally {
            file.lock.unlock();
        }
        try (FileChannel channel = file.channel) {
            if (channel != null && forcing == Forcing.ON_SYNC) {
                Durability.force(channel);
            }
        }
    }

    private void schedule() {
        if (scheduled.compareAndSet(false, true)) {
            FLUSHER.schedule(this::flushInBackground, flushDelayMillis, TimeUnit.MILLISECONDS);
        }
    }

    private void flushInBackground() {
        scheduled.set(false);
        try {
            sync();
        } catch (IOException failure) {
            backgroundFailure.accept(failure);
        } catch (RuntimeException failure) {
            backgroundFailure.accept(new IOException("Deferred durability sync failed unexpectedly.", failure));
        }
    }

    private static void forceDirectory(Path directory) throws IOException {
        try (FileChannel channel = FileChannel.open(directory, StandardOpenOption.READ)) {
            Durability.force(channel);
        } catch (UnsupportedOperationException failure) {
            throw new IOException("Directory cannot be durability-synced: " + directory, failure);
        }
    }

    private static IOException append(IOException failure, IOException additional) {
        if (failure == null) {
            return additional;
        }
        failure.addSuppressed(additional);
        return failure;
    }

    private static ScheduledThreadPoolExecutor createFlusher() {
        ScheduledThreadPoolExecutor executor = new ScheduledThreadPoolExecutor(1, runnable -> {
            Thread thread = new Thread(runnable, "Iris Durability Flush");
            thread.setDaemon(true);
            return thread;
        });
        executor.setKeepAliveTime(30L, TimeUnit.SECONDS);
        executor.allowCoreThreadTimeOut(true);
        executor.setRemoveOnCancelPolicy(true);
        return executor;
    }

    private static final class OpenFile {
        private final Path path;
        private final ReentrantLock lock = new ReentrantLock();
        private FileChannel channel;
        private long end;
        private boolean released;

        private OpenFile(Path path) {
            this.path = path;
        }

        private long append(ByteBuffer record, long maximumBytes, Forcing forcing) throws IOException {
            // An interrupted thread closes the channel it writes to, for every other thread too.
            if (channel == null || !channel.isOpen()) {
                channel = FileChannel.open(path, StandardOpenOption.WRITE);
                end = channel.size();
                channel.position(end);
            }
            long start = end;
            if (start > maximumBytes - record.remaining()) {
                throw new IOException("Append exceeds the size limit of its file: " + path);
            }
            long next = start + record.remaining();
            try {
                while (record.hasRemaining()) {
                    channel.write(record);
                }
            } catch (IOException failure) {
                rollBack(start, forcing, failure);
                throw failure;
            }
            end = next;
            return start;
        }

        private void rollBack(long length, Forcing forcing, IOException failure) throws UncertainAppendException {
            boolean interrupted = Thread.interrupted();
            try {
                if (!channel.isOpen()) {
                    channel = FileChannel.open(path, StandardOpenOption.WRITE);
                }
                channel.truncate(length);
                channel.position(length);
                if (forcing == Forcing.ON_SYNC) {
                    Durability.force(channel);
                }
            } catch (IOException rollback) {
                failure.addSuppressed(rollback);
                throw new UncertainAppendException(path, failure);
            } finally {
                if (interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
        }
    }
}
