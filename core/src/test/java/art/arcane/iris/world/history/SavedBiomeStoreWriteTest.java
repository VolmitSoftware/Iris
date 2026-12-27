package art.arcane.iris.world.history;

import art.arcane.iris.generation.terrain.InferredType;
import art.arcane.iris.world.storage.Durability;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.mockito.MockedStatic;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.spy;

public class SavedBiomeStoreWriteTest {
    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void recordMatchesTheCurrentLengthBodyChecksumFormat() throws Exception {
        Path root = temporaryFolder.newFolder().toPath();
        SavedBiomeStore store = SavedBiomeStore.open(root);
        store.claimAndPersist(chunk(0, 3L));
        assertArrayEquals(expectedRegion(), Files.readAllBytes(regionPath(root)));
    }

    @Test
    public void consecutiveRecordsKeepIndependentlyCompressedBytes() throws Exception {
        Path root = temporaryFolder.newFolder().toPath();
        SavedBiomeStore store = SavedBiomeStore.open(root);
        for (int x = 0; x < 4; x++) {
            store.claimAndPersist(chunk(x, 3L));
        }
        assertArrayEquals(expectedRegion(4), Files.readAllBytes(regionPath(root)));
    }

    @Test
    public void relaxedDurabilityPreservesRecordsWithoutForcingThem() throws Exception {
        String previousMode = System.getProperty(Durability.MODE_PROPERTY);
        Path root = temporaryFolder.newFolder().toPath();
        SavedBiomeStore store = SavedBiomeStore.open(root);
        store.claimAndPersist(chunk(0, 3L));
        store.sync();
        AtomicInteger forces = new AtomicInteger();
        try (MockedStatic<FileChannel> ignored = regionChannels(root, countingForces(forces))) {
            System.setProperty(Durability.MODE_PROPERTY, "relaxed");
            assertTrue(store.claimAndPersist(chunk(1, 3L)));
            store.sync();
        } finally {
            if (previousMode == null) {
                System.clearProperty(Durability.MODE_PROPERTY);
            } else {
                System.setProperty(Durability.MODE_PROPERTY, previousMode);
            }
        }
        assertEquals(0, forces.get());
        assertEquals(chunk(0, 3L), SavedBiomeStore.open(root).get(0, 0).orElseThrow());
        assertEquals(chunk(1, 3L), SavedBiomeStore.open(root).get(1, 0).orElseThrow());
    }

    @Test
    public void encodingAllowsOtherReadsInTheSameRegion() throws Exception {
        SavedBiomeStore store = SavedBiomeStore.open(temporaryFolder.newFolder().toPath());
        CountDownLatch encoding = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        SavedBiomeChunk chunk = pausedChunk(0, 3L, encoding, release);
        ExecutorService workers = Executors.newFixedThreadPool(2);
        try {
            Future<Boolean> writing = workers.submit(() -> store.claimAndPersist(chunk));
            assertTrue(encoding.await(5, TimeUnit.SECONDS));
            Future<?> reading = workers.submit(() -> {
                assertTrue(store.get(1, 0).isEmpty());
                return null;
            });
            reading.get(1, TimeUnit.SECONDS);
            assertFalse(writing.isDone());
            release.countDown();
            assertTrue(writing.get(5, TimeUnit.SECONDS));
        } finally {
            release.countDown();
            drain(workers);
        }
    }

    @Test
    public void appendWritesOneFrameAndPublishesOnceTheWriteCompletes() throws Exception {
        Path root = temporaryFolder.newFolder().toPath();
        SavedBiomeStore store = SavedBiomeStore.open(root);
        store.claimAndPersist(chunk(0, 3L));
        store.sync();
        CountDownLatch writing = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger writes = new AtomicInteger();
        ExecutorService workers = Executors.newSingleThreadExecutor();
        try {
            Future<Boolean> claimed = workers.submit(() -> {
                try (MockedStatic<FileChannel> ignored = regionChannels(root, (source, intercepted) ->
                        doAnswer(invocation -> {
                            writes.incrementAndGet();
                            writing.countDown();
                            await(release);
                            return source.write((ByteBuffer) invocation.getArgument(0));
                        }).when(intercepted).write(any(ByteBuffer.class)))) {
                    return store.claimAndPersist(chunk(1, 3L));
                }
            });
            assertTrue(writing.await(5, TimeUnit.SECONDS));
            assertTrue(store.cached(1, 0).isEmpty());
            assertFalse(claimed.isDone());
            release.countDown();
            assertTrue(claimed.get(5, TimeUnit.SECONDS));
            assertEquals(1, writes.get());
            assertEquals(chunk(1, 3L), store.cached(1, 0).orElseThrow());
            assertEquals(chunk(1, 3L), SavedBiomeStore.open(root).get(1, 0).orElseThrow());
        } finally {
            release.countDown();
            drain(workers);
        }
    }

    @Test
    public void claimsOfOneRegionShareOneOpenFileUntilTheSyncClosesIt() throws Exception {
        Path root = temporaryFolder.newFolder().toPath();
        SavedBiomeStore store = SavedBiomeStore.open(root);
        AtomicInteger opened = new AtomicInteger();
        AtomicInteger closed = new AtomicInteger();
        try (MockedStatic<FileChannel> ignored = regionChannels(root, (source, intercepted) -> {
            opened.incrementAndGet();
            doAnswer(invocation -> {
                closed.incrementAndGet();
                source.close();
                return null;
            }).when(intercepted).close();
        })) {
            for (int x = 0; x < 32; x++) {
                assertTrue(store.claimAndPersist(chunk(x, 3L)));
            }
            assertEquals(1, opened.get());
            assertEquals(0, closed.get());
            store.sync();
            assertEquals(1, closed.get());
        }
    }

    @Test
    public void unpublishedWorldsForceNothingButStillCloseTheirFiles() throws Exception {
        Path root = temporaryFolder.newFolder().toPath();
        SavedBiomeStore store = SavedBiomeStore.open(root, true);
        store.claimAndPersist(chunk(0, 3L));
        store.sync();
        AtomicInteger forces = new AtomicInteger();
        AtomicInteger closed = new AtomicInteger();
        try (MockedStatic<FileChannel> ignored = regionChannels(root, (source, intercepted) -> {
            countingForces(forces).apply(source, intercepted);
            doAnswer(invocation -> {
                closed.incrementAndGet();
                source.close();
                return null;
            }).when(intercepted).close();
        })) {
            assertTrue(store.claimAndPersist(chunk(1, 3L)));
            store.sync();
        }
        assertEquals(0, forces.get());
        assertEquals(1, closed.get());
    }

    @Test
    public void everyRecordFromBeforeACrashIsReadOrCleanlyMissing() throws Exception {
        Path world = temporaryFolder.newFolder().toPath();
        SavedBiomeStore store = SavedBiomeStore.open(world);
        for (int x = 0; x < 3; x++) {
            store.claimAndPersist(chunk(x, 3L));
        }
        byte[] complete = Files.readAllBytes(regionPath(world));
        int[] ends = {20, 20 + (complete.length - 20) / 3, 20 + (complete.length - 20) / 3 * 2, complete.length};
        for (int length = ends[0]; length <= complete.length; length++) {
            Path crashed = temporaryFolder.newFolder().toPath();
            Files.createDirectories(regionPath(crashed).getParent());
            Files.write(regionPath(crashed), Arrays.copyOf(complete, length));
            SavedBiomeStore reopened = SavedBiomeStore.open(crashed);
            for (int x = 0; x < 3; x++) {
                assertEquals(length >= ends[x + 1] ? Optional.of(chunk(x, 3L)) : Optional.empty(), reopened.get(x, 0));
            }
            for (int x = 0; x < 3; x++) {
                assertEquals(length < ends[x + 1], reopened.claimAndPersist(chunk(x, 3L)));
            }
            reopened.sync();
            assertArrayEquals(complete, Files.readAllBytes(regionPath(crashed)));
        }
    }

    @Test
    public void unexpectedFailureRejectsFurtherAccess() throws Exception {
        Path root = temporaryFolder.newFolder().toPath();
        SavedBiomeStore store = SavedBiomeStore.open(root);
        store.claimAndPersist(chunk(0, 3L));
        store.sync();
        IllegalStateException failure = new IllegalStateException("Unexpected channel failure");
        try (MockedStatic<FileChannel> ignored = regionChannels(root, (source, intercepted) ->
                doAnswer(invocation -> {
                    throw failure;
                }).when(intercepted).write(any(ByteBuffer.class)))) {
            assertSame(failure, assertThrows(IllegalStateException.class, () -> store.claimAndPersist(chunk(1, 3L))));
        }
        assertSame(failure, assertThrows(IOException.class, () -> store.claimAndPersist(chunk(2, 3L))).getCause().getCause());
        assertSame(failure, assertThrows(IOException.class, () -> store.get(5, 0)).getCause().getCause());
    }

    @Test
    public void syncForcesAppendedRegionsOnce() throws Exception {
        Path root = temporaryFolder.newFolder().toPath();
        SavedBiomeStore store = SavedBiomeStore.open(root);
        store.claimAndPersist(chunk(0, 3L));
        store.sync();
        AtomicInteger forces = new AtomicInteger();
        try (MockedStatic<FileChannel> ignored = regionChannels(root, countingForces(forces))) {
            assertTrue(store.claimAndPersist(chunk(1, 3L)));
            assertTrue(store.claimAndPersist(chunk(2, 3L)));
            assertEquals(0, forces.get());
            store.sync();
            assertEquals(1, forces.get());
            store.sync();
            assertEquals(1, forces.get());
        }
        assertEquals(chunk(2, 3L), SavedBiomeStore.open(root).get(2, 0).orElseThrow());
    }

    @Test
    public void failedSyncRejectsFurtherClaimsButKeepsWrittenRecords() throws Exception {
        Path root = temporaryFolder.newFolder().toPath();
        SavedBiomeStore store = SavedBiomeStore.open(root);
        IOException failure = new IOException("Deferred saved biome force failed");
        try (MockedStatic<FileChannel> ignored = regionChannels(root, (source, intercepted) ->
                doAnswer(invocation -> {
                    throw failure;
                }).when(intercepted).force(true))) {
            store.claimAndPersist(chunk(0, 3L));
            assertSame(failure, assertThrows(IOException.class, store::sync));
        }
        assertSame(failure, assertThrows(IOException.class, () -> store.claimAndPersist(chunk(1, 3L))).getCause());
        assertSame(failure, assertThrows(IOException.class, () -> store.get(5, 0)).getCause());
        SavedBiomeStore reopened = SavedBiomeStore.open(root);
        assertEquals(chunk(0, 3L), reopened.get(0, 0).orElseThrow());
        assertTrue(reopened.get(1, 0).isEmpty());
    }

    @Test
    public void failedWriteRollsBackWithoutPublishingAndRetainsRollbackFailure() throws Exception {
        for (boolean failRollback : List.of(false, true)) {
            Path root = temporaryFolder.newFolder().toPath();
            SavedBiomeStore store = SavedBiomeStore.open(root);
            store.claimAndPersist(chunk(0, 3L));
            store.sync();
            byte[] original = Files.readAllBytes(regionPath(root));
            IOException failure = new IOException("Saved biome write failed");
            IOException rollback = new IOException("Saved biome rollback force failed");
            IOException reported;
            try (MockedStatic<FileChannel> ignored = regionChannels(root, (source, intercepted) -> {
                doAnswer(invocation -> {
                    ByteBuffer record = invocation.getArgument(0);
                    source.write(record.slice(0, 7));
                    throw failure;
                }).when(intercepted).write(any(ByteBuffer.class));
                doAnswer(invocation -> {
                    if (failRollback) {
                        throw rollback;
                    }
                    source.force(true);
                    return null;
                }).when(intercepted).force(true);
            })) {
                reported = assertThrows(IOException.class, () -> store.claimAndPersist(chunk(1, 3L)));
            }
            assertArrayEquals(original, Files.readAllBytes(regionPath(root)));
            assertTrue(store.cached(1, 0).isEmpty());
            assertTrue(SavedBiomeStore.open(root).get(1, 0).isEmpty());
            if (failRollback) {
                assertSame(failure, reported.getCause());
                assertArrayEquals(new Throwable[]{rollback}, failure.getSuppressed());
                assertSame(reported, assertThrows(IOException.class,
                        () -> store.claimAndPersist(chunk(1, 3L))).getCause());
                assertTrue(SavedBiomeStore.open(root).claimAndPersist(chunk(1, 3L)));
            } else {
                assertSame(failure, reported);
                assertThrows(IOException.class, () -> store.claimAndPersist(chunk(1, 3L)));
                store.sync();
                assertTrue(store.claimAndPersist(chunk(1, 3L)));
            }
        }
    }

    @Test
    public void claimsRecheckDuplicatesAndConflictsAfterConcurrentEncoding() throws Exception {
        for (long secondActivation : List.of(3L, 4L)) {
            Path root = temporaryFolder.newFolder().toPath();
            SavedBiomeStore store = SavedBiomeStore.open(root);
            CountDownLatch encoding = new CountDownLatch(2);
            CountDownLatch release = new CountDownLatch(1);
            SavedBiomeChunk first = pausedChunk(0, 3L, encoding, release);
            SavedBiomeChunk second = secondActivation == 3L ? first : pausedChunk(0, secondActivation, encoding, release);
            ExecutorService workers = Executors.newFixedThreadPool(2);
            try {
                Future<ClaimResult> left = workers.submit(() -> claimResult(store, first));
                Future<ClaimResult> right = workers.submit(() -> claimResult(store, second));
                assertTrue(encoding.await(5, TimeUnit.SECONDS));
                release.countDown();
                ClaimResult leftResult = left.get(5, TimeUnit.SECONDS);
                ClaimResult rightResult = right.get(5, TimeUnit.SECONDS);
                assertTrue(leftResult.added() ^ rightResult.added());
                ClaimResult loser = leftResult.added() ? rightResult : leftResult;
                if (secondActivation == 3L) {
                    assertNull(loser.failure());
                } else {
                    assertNotNull(loser.failure());
                }
                long winner = leftResult.added() ? 3L : secondActivation;
                assertEquals(chunk(0, winner), SavedBiomeStore.open(root).get(0, 0).orElseThrow());
            } finally {
                release.countDown();
                drain(workers);
            }
        }
    }

    @Test
    public void appendReloadsRegionOffsetsAfterPruningDuringEncoding() throws Exception {
        Path root = temporaryFolder.newFolder().toPath();
        SavedBiomeStore store = SavedBiomeStore.open(root);
        store.claimAndPersist(chunk(0, 3L));
        store.claimAndPersist(chunk(1, 3L));
        CountDownLatch encoding = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        SavedBiomeChunk pending = pausedChunk(2, 3L, encoding, release);
        ExecutorService workers = Executors.newFixedThreadPool(2);
        try {
            Future<Boolean> writing = workers.submit(() -> store.claimAndPersist(pending));
            assertTrue(encoding.await(5, TimeUnit.SECONDS));
            Future<Integer> pruned = workers.submit(() -> store.discardUnstoredClaims(
                    WorldChunkInventory.ofPackedChunks(ChunkGenerationOwnership.packChunk(1, 0)), Set.of(3L)));
            assertEquals(1, (int) pruned.get(1, TimeUnit.SECONDS));
            release.countDown();
            assertTrue(writing.get(5, TimeUnit.SECONDS));
            assertTrue(store.get(0, 0).isEmpty());
            assertEquals(chunk(1, 3L), store.get(1, 0).orElseThrow());
            SavedBiomeStore reopened = SavedBiomeStore.open(root);
            assertTrue(reopened.get(0, 0).isEmpty());
            assertEquals(chunk(1, 3L), reopened.get(1, 0).orElseThrow());
            assertEquals(chunk(2, 3L), reopened.get(2, 0).orElseThrow());
        } finally {
            release.countDown();
            drain(workers);
        }
    }

    private static MockedStatic<FileChannel> regionChannels(Path root, ChannelMutation mutation) {
        Path region = regionPath(root);
        return mockStatic(FileChannel.class, invocation -> {
            FileChannel source = (FileChannel) invocation.callRealMethod();
            if (invocation.getMethod().getParameterCount() != 2 || !region.equals(invocation.getArgument(0))) {
                return source;
            }
            FileChannel intercepted = mock(FileChannel.class, delegatesTo(source));
            mutation.apply(source, intercepted);
            return intercepted;
        });
    }

    private static ChannelMutation countingForces(AtomicInteger forces) {
        return (source, intercepted) -> doAnswer(invocation -> {
            forces.incrementAndGet();
            source.force(true);
            return null;
        }).when(intercepted).force(true);
    }

    @FunctionalInterface
    private interface ChannelMutation {
        void apply(FileChannel source, FileChannel intercepted) throws IOException;
    }

    private static ClaimResult claimResult(SavedBiomeStore store, SavedBiomeChunk chunk) {
        try {
            return new ClaimResult(store.claimAndPersist(chunk), null);
        } catch (IOException failure) {
            return new ClaimResult(false, failure);
        }
    }

    private static SavedBiomeChunk pausedChunk(int x, long activation, CountDownLatch encoding, CountDownLatch release) {
        SavedBiomeChunk chunk = spy(chunk(x, activation));
        doAnswer(invocation -> {
            if (release.getCount() > 0) {
                encoding.countDown();
                await(release);
            }
            return invocation.callRealMethod();
        }).when(chunk).column(0, 0);
        return chunk;
    }

    private static void await(CountDownLatch latch) throws IOException {
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) {
                throw new IOException("Timed out waiting for saved biome write");
            }
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted waiting for saved biome write", failure);
        }
    }

    private static void drain(ExecutorService workers) throws InterruptedException {
        workers.shutdown();
        assertTrue(workers.awaitTermination(10, TimeUnit.SECONDS));
    }

    private static SavedBiomeChunk chunk(int x, long activation) {
        SavedBiomeChunk.Cell cell = new SavedBiomeChunk.Cell(activation, "biome/main", "region/main", InferredType.LAND);
        SavedBiomeChunk.Column column = new SavedBiomeChunk.Column(cell, cell,
                List.of(new SavedBiomeChunk.Span(-64, 320, cell)));
        SavedBiomeChunk.Builder builder = SavedBiomeChunk.builder(new SavedBiomeChunk.Header(x, 0, activation, -64, 384));
        for (int z = 0; z < 16; z++) {
            for (int localX = 0; localX < 16; localX++) {
                builder.column(localX, z, column);
            }
        }
        return builder.build();
    }

    private static Path regionPath(Path root) {
        return root.resolve("iris/generation/biomes/r.0.0.ibio");
    }

    private static byte[] expectedRegion() throws IOException {
        return expectedRegion(1);
    }

    private static byte[] expectedRegion(int records) throws IOException {
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        DataOutputStream data = new DataOutputStream(raw);
        data.writeLong(3L);
        data.writeInt(-64);
        data.writeInt(384);
        data.writeInt(1);
        data.writeLong(3L);
        data.writeByte(0);
        data.writeUTF("biome/main");
        data.writeUTF("region/main");
        data.writeByte(InferredType.LAND.ordinal());
        data.writeInt(1);
        data.write(new byte[]{0, 0, 1, (byte) 0x80, 3, 0});
        data.write(new byte[256]);
        ByteArrayOutputStream region = new ByteArrayOutputStream();
        DataOutputStream output = new DataOutputStream(region);
        output.writeInt(0x4942494F);
        output.writeInt(2);
        output.writeInt(0);
        output.writeInt(0);
        output.writeInt(checksum(region.toByteArray()));
        for (int x = 0; x < records; x++) {
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            DataOutputStream coordinates = new DataOutputStream(body);
            coordinates.writeInt(x);
            coordinates.writeInt(0);
            coordinates.writeInt(raw.size());
            Deflater deflater = new Deflater(Deflater.BEST_SPEED);
            try (DeflaterOutputStream compressed = new DeflaterOutputStream(coordinates, deflater)) {
                raw.writeTo(compressed);
            } finally {
                deflater.end();
            }
            output.writeInt(body.size());
            output.write(body.toByteArray());
            output.writeInt(checksum(body.toByteArray()));
        }
        return region.toByteArray();
    }

    private static int checksum(byte[] bytes) {
        CRC32 checksum = new CRC32();
        checksum.update(bytes);
        return (int) checksum.getValue();
    }

    private record ClaimResult(boolean added, IOException failure) {
    }
}
