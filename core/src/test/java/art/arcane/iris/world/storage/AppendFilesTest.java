package art.arcane.iris.world.storage;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.mockito.MockedStatic;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;

public class AppendFilesTest {
    private static final long NEVER_MILLIS = TimeUnit.HOURS.toMillis(1L);
    private static final long LIMIT = 1L << 20;

    @Rule
    public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void appendsReturnTheirOffsetsAndShareOneOpenFileUntilTheSync() throws Exception {
        Path file = file(new byte[]{9, 9});
        AppendFiles files = files(AppendFiles.Forcing.ON_SYNC);
        Channels channels = new Channels();
        try (MockedStatic<FileChannel> ignored = channels.intercept()) {
            assertEquals(2L, files.append(file, bytes(1, 2, 3), LIMIT));
            assertEquals(5L, files.append(file, bytes(4), LIMIT));
            assertArrayEquals(new byte[]{9, 9, 1, 2, 3, 4}, Files.readAllBytes(file));
            assertEquals(Map.of(file, 1), counts(channels.opens));
            assertTrue(channels.forces.isEmpty());

            files.sync();
            assertEquals(Map.of(file, 1), counts(channels.forces));
            assertEquals(Map.of(file, 1), counts(channels.closes));
            files.sync();
            assertEquals(Map.of(file, 1), counts(channels.forces));

            assertEquals(6L, files.append(file, bytes(5), LIMIT));
            assertEquals(Map.of(file, 2), counts(channels.opens));
        }
        files.sync();
        assertEquals(0, files.openFileCount());
        assertArrayEquals(new byte[]{9, 9, 1, 2, 3, 4, 5}, Files.readAllBytes(file));
    }

    @Test
    public void theBackgroundPassForcesAndClosesWhatWasWritten() throws Exception {
        Path file = file(new byte[0]);
        AppendFiles files = new AppendFiles(AppendFiles.Forcing.ON_SYNC, 10L, failure -> {
            throw new AssertionError(failure);
        });
        Channels channels = new Channels();
        try (MockedStatic<FileChannel> ignored = channels.intercept()) {
            files.append(file, bytes(1), LIMIT);
        }
        assertTrue(channels.closed.await(5L, TimeUnit.SECONDS));
        assertEquals(Map.of(file, 1), counts(channels.forces));
        assertEquals(0, files.openFileCount());
    }

    @Test
    public void backgroundFailuresReachTheStore() throws Exception {
        Path file = file(new byte[0]);
        CountDownLatch reported = new CountDownLatch(1);
        AtomicReference<IOException> failure = new AtomicReference<>();
        AppendFiles files = new AppendFiles(AppendFiles.Forcing.ON_SYNC, 10L, background -> {
            failure.set(background);
            reported.countDown();
        });
        Channels channels = new Channels();
        channels.forceFailure = new IOException("force failed");
        try (MockedStatic<FileChannel> ignored = channels.intercept()) {
            files.append(file, bytes(1), LIMIT);
        }
        assertTrue(reported.await(5L, TimeUnit.SECONDS));
        assertSame(channels.forceFailure, failure.get());
        assertEquals(Map.of(file, 1), counts(channels.closes));
    }

    @Test
    public void aFailedSyncStillForcesAndClosesTheOtherFiles() throws Exception {
        Path failing = file(new byte[0]);
        Path other = file(new byte[0]);
        AppendFiles files = files(AppendFiles.Forcing.ON_SYNC);
        Channels broken = new Channels();
        broken.forceFailure = new IOException("force failed");
        Channels working = new Channels();
        try (MockedStatic<FileChannel> ignored = broken.intercept()) {
            files.append(failing, bytes(1), LIMIT);
        }
        try (MockedStatic<FileChannel> ignored = working.intercept()) {
            files.append(other, bytes(1), LIMIT);
        }
        assertSame(broken.forceFailure, assertThrows(IOException.class, files::sync));
        assertEquals(Map.of(failing, 1), counts(broken.closes));
        assertEquals(Map.of(other, 1), counts(working.forces));
        assertEquals(Map.of(other, 1), counts(working.closes));
        files.sync();
    }

    @Test
    public void aFailedWriteLeavesTheFileAsItWasAndTheNextAppendWorks() throws Exception {
        Path file = file(new byte[]{9});
        AppendFiles files = files(AppendFiles.Forcing.ON_SYNC);
        Channels channels = new Channels();
        channels.writeFailure = new IOException("write failed");
        try (MockedStatic<FileChannel> ignored = channels.intercept()) {
            assertSame(channels.writeFailure, assertThrows(IOException.class, () -> files.append(file, bytes(1, 2, 3), LIMIT)));
            assertArrayEquals(new byte[]{9}, Files.readAllBytes(file));
            assertEquals(Map.of(file, 1), counts(channels.forces));
            assertEquals(1L, files.append(file, bytes(4, 5), LIMIT));
        }
        files.sync();
        assertArrayEquals(new byte[]{9, 4, 5}, Files.readAllBytes(file));
    }

    @Test
    public void aFailedRollbackIsReportedAsUncertain() throws Exception {
        Path file = file(new byte[]{9});
        AppendFiles files = files(AppendFiles.Forcing.ON_SYNC);
        Channels channels = new Channels();
        channels.writeFailure = new IOException("write failed");
        channels.forceFailure = new IOException("rollback failed");
        try (MockedStatic<FileChannel> ignored = channels.intercept()) {
            IOException reported = assertThrows(UncertainAppendException.class, () -> files.append(file, bytes(1), LIMIT));
            assertSame(channels.writeFailure, reported.getCause());
            assertArrayEquals(new Throwable[]{channels.forceFailure}, channels.writeFailure.getSuppressed());
        }
    }

    @Test
    public void anInterruptedWriteFailsAloneAndKeepsTheFileUsable() throws Exception {
        Path file = file(new byte[]{9});
        AppendFiles files = files(AppendFiles.Forcing.ON_SYNC);
        files.append(file, bytes(1), LIMIT);
        AtomicBoolean interrupted = new AtomicBoolean();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread thread = Thread.ofPlatform().start(() -> {
            Thread.currentThread().interrupt();
            failure.set(assertThrows(IOException.class, () -> files.append(file, bytes(2), LIMIT)));
            interrupted.set(Thread.currentThread().isInterrupted());
        });
        thread.join(5_000L);
        assertFalse(failure.get() instanceof UncertainAppendException);
        assertTrue(interrupted.get());
        assertEquals(2L, files.append(file, bytes(3), LIMIT));
        files.sync();
        assertArrayEquals(new byte[]{9, 1, 3}, Files.readAllBytes(file));
    }

    @Test
    public void anAppendOverTheLimitIsRefusedBeforeItWrites() throws Exception {
        Path file = file(new byte[]{9});
        AppendFiles files = files(AppendFiles.Forcing.ON_SYNC);
        assertThrows(IOException.class, () -> files.append(file, bytes(1, 2, 3), 3L));
        assertEquals(1L, files.append(file, bytes(1, 2), 3L));
        files.sync();
        assertArrayEquals(new byte[]{9, 1, 2}, Files.readAllBytes(file));
    }

    @Test
    public void aMissingFileIsNotCreated() throws Exception {
        Path file = temporaryFolder.getRoot().toPath().resolve("missing");
        AppendFiles files = files(AppendFiles.Forcing.ON_SYNC);
        assertThrows(NoSuchFileException.class, () -> files.append(file, bytes(1), LIMIT));
        files.sync();
        assertFalse(Files.exists(file));
    }

    @Test
    public void releaseClosesOnlyItsFile() throws Exception {
        Path replaced = file(new byte[0]);
        Path other = file(new byte[0]);
        AppendFiles files = files(AppendFiles.Forcing.ON_SYNC);
        Channels channels = new Channels();
        try (MockedStatic<FileChannel> ignored = channels.intercept()) {
            files.append(replaced, bytes(1), LIMIT);
            files.append(other, bytes(1), LIMIT);
            files.release(replaced);
            assertEquals(Map.of(replaced, 1), counts(channels.forces));
            assertEquals(Map.of(replaced, 1), counts(channels.closes));
            Files.delete(replaced);
            Files.write(replaced, new byte[]{7, 7, 7});
            assertEquals(3L, files.append(replaced, bytes(1), LIMIT));
        }
        files.sync();
        assertArrayEquals(new byte[]{7, 7, 7, 1}, Files.readAllBytes(replaced));
    }

    @Test
    public void syncForcesLinkedDirectoriesOnce() throws Exception {
        assumeTrue(File.separatorChar != '\\');
        Path directory = temporaryFolder.newFolder().toPath();
        AppendFiles files = files(AppendFiles.Forcing.ON_SYNC);
        files.linked(directory);
        Channels channels = new Channels();
        try (MockedStatic<FileChannel> ignored = channels.intercept()) {
            files.sync();
            files.sync();
        }
        assertEquals(Map.of(directory, 1), counts(channels.forces));
    }

    @Test
    public void nothingIsForcedWhenNobodyNeedsItButFilesAreStillClosed() throws Exception {
        Path file = file(new byte[0]);
        AppendFiles files = files(AppendFiles.Forcing.NEVER);
        Channels channels = new Channels();
        try (MockedStatic<FileChannel> ignored = channels.intercept()) {
            files.append(file, bytes(1), LIMIT);
            files.linked(file.getParent());
            files.sync();
        }
        assertTrue(channels.forces.isEmpty());
        assertEquals(Map.of(file, 1), counts(channels.closes));
    }

    @Test
    public void relaxedModeForcesNothing() throws Exception {
        Path file = file(new byte[0]);
        String previous = System.getProperty(Durability.MODE_PROPERTY);
        System.setProperty(Durability.MODE_PROPERTY, "relaxed");
        Channels channels = new Channels();
        try (MockedStatic<FileChannel> ignored = channels.intercept()) {
            AppendFiles files = files(AppendFiles.Forcing.ON_SYNC);
            files.append(file, bytes(1), LIMIT);
            files.linked(file.getParent());
            files.sync();
        } finally {
            if (previous == null) {
                System.clearProperty(Durability.MODE_PROPERTY);
            } else {
                System.setProperty(Durability.MODE_PROPERTY, previous);
            }
        }
        assertTrue(channels.forces.isEmpty());
        assertEquals(Map.of(file, 1), counts(channels.closes));
    }

    @Test
    public void appendsFromManyThreadsNeverOverlapWhilePassesCloseTheFile() throws Exception {
        Path file = file(new byte[0]);
        AppendFiles files = files(AppendFiles.Forcing.NEVER);
        ExecutorService threads = Executors.newFixedThreadPool(8);
        AtomicBoolean running = new AtomicBoolean(true);
        try {
            Future<?> passes = threads.submit(() -> {
                while (running.get()) {
                    files.sync();
                }
                return null;
            });
            List<Future<?>> appends = new ArrayList<>();
            for (int thread = 1; thread <= 7; thread++) {
                byte id = (byte) thread;
                appends.add(threads.submit(() -> {
                    for (int index = 0; index < 300; index++) {
                        files.append(file, ByteBuffer.wrap(new byte[]{id, id, id, id, id}), LIMIT);
                    }
                    return null;
                }));
            }
            for (Future<?> append : appends) {
                append.get(20L, TimeUnit.SECONDS);
            }
            running.set(false);
            passes.get(5L, TimeUnit.SECONDS);
        } finally {
            running.set(false);
            threads.shutdownNow();
            assertTrue(threads.awaitTermination(5L, TimeUnit.SECONDS));
        }
        files.sync();
        byte[] written = Files.readAllBytes(file);
        assertEquals(7 * 300 * 5, written.length);
        for (int start = 0; start < written.length; start += 5) {
            for (int index = 1; index < 5; index++) {
                assertEquals(written[start], written[start + index]);
            }
        }
    }

    private Path file(byte[] content) throws IOException {
        Path file = temporaryFolder.newFile().toPath();
        Files.write(file, content);
        return file;
    }

    private static AppendFiles files(AppendFiles.Forcing forcing) {
        return new AppendFiles(forcing, NEVER_MILLIS, failure -> {
            throw new AssertionError(failure);
        });
    }

    private static ByteBuffer bytes(int... values) {
        byte[] bytes = new byte[values.length];
        for (int index = 0; index < values.length; index++) {
            bytes[index] = (byte) values[index];
        }
        return ByteBuffer.wrap(bytes);
    }

    private static Map<Path, Integer> counts(Map<Path, AtomicInteger> counted) {
        Map<Path, Integer> values = new ConcurrentHashMap<>();
        counted.forEach((path, count) -> values.put(path, count.get()));
        return values;
    }

    private static final class Channels {
        private final Map<Path, AtomicInteger> opens = new ConcurrentHashMap<>();
        private final Map<Path, AtomicInteger> forces = new ConcurrentHashMap<>();
        private final Map<Path, AtomicInteger> closes = new ConcurrentHashMap<>();
        private final CountDownLatch closed = new CountDownLatch(1);
        private final AtomicInteger failedWrites = new AtomicInteger();
        private IOException writeFailure;
        private IOException forceFailure;

        private MockedStatic<FileChannel> intercept() {
            return mockStatic(FileChannel.class, invocation -> {
                FileChannel source = (FileChannel) invocation.callRealMethod();
                if (invocation.getMethod().getParameterCount() != 2) {
                    return source;
                }
                Path path = invocation.getArgument(0);
                count(opens, path);
                FileChannel intercepted = mock(FileChannel.class, delegatesTo(source));
                doAnswer(write -> {
                    ByteBuffer record = write.getArgument(0);
                    if (writeFailure != null && failedWrites.getAndIncrement() == 0) {
                        source.write(record.slice(0, 1));
                        throw writeFailure;
                    }
                    return source.write(record);
                }).when(intercepted).write(any(ByteBuffer.class));
                doAnswer(force -> {
                    count(forces, path);
                    if (forceFailure != null) {
                        throw forceFailure;
                    }
                    source.force(true);
                    return null;
                }).when(intercepted).force(true);
                doAnswer(close -> {
                    count(closes, path);
                    source.close();
                    closed.countDown();
                    return null;
                }).when(intercepted).close();
                return intercepted;
            });
        }

        private static void count(Map<Path, AtomicInteger> counted, Path path) {
            counted.computeIfAbsent(path, ignored -> new AtomicInteger()).incrementAndGet();
        }
    }
}
