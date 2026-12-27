package art.arcane.iris.world.history;

import art.arcane.iris.generation.terrain.InferredType;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class SavedBiomeStoreConcurrencyTest {
    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void independentOriginRegionsPersistWhileOneRegionRemainsLocked() throws Exception {
        Path root = temporaryFolder.newFolder().toPath();
        SavedBiomeStore store = SavedBiomeStore.open(root);
        Object lockedRegion = regionLock(store, 0, 0);
        List<SavedBiomeChunk> independent = List.of(chunk(-1, -1, 3L), chunk(-1, 0, 3L), chunk(0, -1, 3L));
        Set<Object> owners = Collections.newSetFromMap(new IdentityHashMap<>());
        owners.add(lockedRegion);
        for (SavedBiomeChunk chunk : independent) {
            Object owner = regionLock(store, chunk.chunkX(), chunk.chunkZ());
            assertTrue(owners.add(owner));
            assertSame(owner, regionLock(store, chunk.chunkX() & ~31, chunk.chunkZ() & ~31));
            assertSame(owner, regionLock(store, chunk.chunkX() | 31, chunk.chunkZ() | 31));
        }
        CountDownLatch started = new CountDownLatch(4);
        ExecutorService workers = Executors.newFixedThreadPool(4);
        List<Future<Boolean>> writes = new ArrayList<>();
        Future<Boolean> sameRegion;
        try {
            synchronized (lockedRegion) {
                for (SavedBiomeChunk chunk : independent) {
                    writes.add(workers.submit(() -> {
                        started.countDown();
                        return store.claimAndPersist(chunk);
                    }));
                }
                sameRegion = workers.submit(() -> {
                    started.countDown();
                    return store.claimAndPersist(chunk(31, 31, 3L));
                });
                assertTrue(started.await(5, TimeUnit.SECONDS));
                for (Future<Boolean> write : writes) {
                    assertTrue(write.get(5, TimeUnit.SECONDS));
                }
                assertFalse(sameRegion.isDone());
                assertTrue(store.cached(31, 31).isEmpty());
                assertSame(lockedRegion, regionLock(store, 31, 31));
            }
            assertTrue(sameRegion.get(5, TimeUnit.SECONDS));
            SavedBiomeStore reopened = SavedBiomeStore.open(root);
            for (SavedBiomeChunk chunk : independent) {
                assertEquals(chunk, reopened.get(chunk.chunkX(), chunk.chunkZ()).orElseThrow());
            }
            assertEquals(chunk(31, 31, 3L), reopened.get(31, 31).orElseThrow());
        } finally {
            workers.shutdownNow();
            assertTrue(workers.awaitTermination(10, TimeUnit.SECONDS));
        }
    }

    @Test
    public void claimsFromManyThreadsAllComeBackWhileSyncsCloseTheFiles() throws Exception {
        Path root = temporaryFolder.newFolder().toPath();
        SavedBiomeStore store = SavedBiomeStore.open(root);
        AtomicInteger next = new AtomicInteger();
        AtomicBoolean running = new AtomicBoolean(true);
        ExecutorService workers = Executors.newFixedThreadPool(9);
        try {
            Future<?> syncs = workers.submit(() -> {
                while (running.get()) {
                    store.sync();
                }
                return null;
            });
            List<Future<Integer>> claims = new ArrayList<>();
            for (int thread = 0; thread < 8; thread++) {
                claims.add(workers.submit(() -> {
                    int added = 0;
                    for (int index = next.getAndIncrement(); index < 512; index = next.getAndIncrement()) {
                        added += store.claimAndPersist(chunk((index >> 1) & 63, index >> 7, 3L)) ? 1 : 0;
                    }
                    return added;
                }));
            }
            int added = 0;
            for (Future<Integer> claim : claims) {
                added += claim.get(30, TimeUnit.SECONDS);
            }
            assertEquals(256, added);
            running.set(false);
            syncs.get(5, TimeUnit.SECONDS);
        } finally {
            running.set(false);
            workers.shutdownNow();
            assertTrue(workers.awaitTermination(10, TimeUnit.SECONDS));
        }
        SavedBiomeStore reopened = SavedBiomeStore.open(root);
        for (int index = 0; index < 256; index++) {
            assertEquals(chunk(index & 63, index >> 6, 3L), reopened.get(index & 63, index >> 6).orElseThrow());
        }
    }

    private static SavedBiomeChunk chunk(int x, int z, long activation) {
        SavedBiomeChunk.Cell cell = new SavedBiomeChunk.Cell(activation, "biome", "region", InferredType.LAND);
        SavedBiomeChunk.Column column = new SavedBiomeChunk.Column(cell, cell,
                List.of(new SavedBiomeChunk.Span(-64, 320, cell)));
        SavedBiomeChunk.Builder builder = SavedBiomeChunk.builder(new SavedBiomeChunk.Header(x, z, activation, -64, 384));
        for (int localZ = 0; localZ < 16; localZ++) {
            for (int localX = 0; localX < 16; localX++) {
                builder.column(localX, localZ, column);
            }
        }
        return builder.build();
    }

    private static Object regionLock(SavedBiomeStore store, int x, int z) throws ReflectiveOperationException {
        Method lock = SavedBiomeStore.class.getDeclaredMethod("regionLock", int.class, int.class);
        lock.setAccessible(true);
        return lock.invoke(store, x, z);
    }
}
