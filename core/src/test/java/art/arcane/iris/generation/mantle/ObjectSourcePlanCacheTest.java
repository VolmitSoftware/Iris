package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.memory.MemoryBudget;
import art.arcane.volmlib.util.cache.CacheKey;
import art.arcane.volmlib.util.mantle.runtime.Mantle;
import art.arcane.volmlib.util.matter.Matter;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class ObjectSourcePlanCacheTest {
    @Test
    public void untouchedDestinationsReuseTheSourceIndexWithoutRebuilding() {
        ObjectSourcePlanCache cache = limited(1024L * 1024L);
        AtomicInteger builds = new AtomicInteger();
        ObjectSourcePlan plan = planTouching(new int[]{0, 0}, new int[]{1, 0});
        for (int x = -7; x <= 7; x++) {
            for (int z = -7; z <= 7; z++) {
                if ((x == 0 || x == 1) && z == 0) {
                    continue;
                }
                assertNull(cache.acquire(0, 0, x, z, 7, () -> {
                    builds.incrementAndGet();
                    return plan;
                }));
            }
        }
        assertEquals(1, builds.get());
        assertSame(plan, cache.acquire(0, 0, 1, 0, 7, () -> {
            builds.incrementAndGet();
            return plan;
        }));
        assertEquals(1, builds.get());
        ObjectSourcePlanCache.Stats stats = cache.stats();
        assertEquals(1L, stats.builds());
        assertEquals(224L, stats.lookups());
        assertEquals(0L, stats.drained());
    }

    @Test
    public void everyDestinationConsumesARetainedPlanOnceAndRepeatsRebuild() {
        ObjectSourcePlanCache cache = limited(1024L * 1024L);
        AtomicInteger builds = new AtomicInteger();
        ObjectSourcePlan plan = planTouching(new int[]{0, 0}, new int[]{1, 0});
        ObjectSourcePlan rebuilt = planTouching(new int[]{0, 0}, new int[]{1, 0});
        assertSame(plan, cache.acquire(0, 0, 0, 0, 7, () -> {
            builds.incrementAndGet();
            return plan;
        }));
        long retainedBeforeDrain = cache.stats().retainedBytes();
        assertSame(plan, cache.acquire(0, 0, 1, 0, 7, () -> {
            builds.incrementAndGet();
            return rebuilt;
        }));
        assertEquals(1, builds.get());
        assertEquals(1L, cache.stats().drained());
        assertTrue(cache.stats().retainedBytes() < retainedBeforeDrain);

        assertNull(cache.acquire(0, 0, 2, 0, 7, () -> {
            builds.incrementAndGet();
            return rebuilt;
        }));
        assertSame(rebuilt, cache.acquire(0, 0, 0, 0, 7, () -> {
            builds.incrementAndGet();
            return rebuilt;
        }));
        assertEquals(2, builds.get());
        assertEquals(1L, cache.stats().replays());
        assertSame(rebuilt, cache.acquire(0, 0, 1, 0, 7, () -> {
            builds.incrementAndGet();
            return plan;
        }));
        assertEquals(2, builds.get());
        assertEquals(2L, cache.stats().drained());
    }

    @Test
    public void sourcesRetireOnceEveryDestinationInReachAskedForThem() {
        ObjectSourcePlanCache cache = limited(1024L * 1024L);
        AtomicInteger builds = new AtomicInteger();
        ObjectSourcePlan plan = planTouching(new int[]{0, 0}, new int[]{1, 0});
        int returned = 0;
        int visits = 0;
        for (int x = 7; x >= -7; x--) {
            for (int z = -7; z <= 7; z++) {
                if (cache.acquire(0, 0, x, z, 7, () -> {
                    builds.incrementAndGet();
                    return plan;
                }) != null) {
                    returned++;
                }
                if (++visits < 225) {
                    assertEquals(1L, cache.estimatedSize());
                }
            }
        }

        assertEquals(2, returned);
        assertEquals(1, builds.get());
        assertEquals(0L, cache.estimatedSize());
        assertEquals(1L, cache.stats().retired());
        assertSame(plan, cache.acquire(0, 0, 1, 0, 7, () -> {
            builds.incrementAndGet();
            return plan;
        }));
        assertEquals(2, builds.get());
    }

    @Test
    public void emptyPlansAreRetainedAsIndexesAndNeverRebuilt() {
        ObjectSourcePlanCache cache = limited(1024L * 1024L);
        AtomicInteger builds = new AtomicInteger();
        for (int sweep = 0; sweep < 3; sweep++) {
            for (int chunk = 0; chunk < 1000; chunk++) {
                assertNull(cache.acquire(chunk, 0, chunk, 0, 7, () -> {
                    builds.incrementAndGet();
                    return new ObjectSourcePlan(List.of());
                }));
            }
        }
        assertEquals(1000, builds.get());
        assertEquals(1000L, cache.estimatedSize());
        cache.clear();
        assertEquals(0L, cache.estimatedSize());
    }

    @Test
    public void unrelatedCoordinatesBuildWhileAnotherPlanIsPending() throws Exception {
        ObjectSourcePlanCache cache = limited(4096L);
        ObjectSourcePlan first = planTouching(new int[]{32113, 37});
        ObjectSourcePlan second = planTouching(new int[]{32667, 37});
        CountDownLatch firstEntered = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            assertEquals(Long.hashCode(CacheKey.mix(CacheKey.key(32113, 37))),
                    Long.hashCode(CacheKey.mix(CacheKey.key(32667, 37))));
            Future<ObjectSourcePlan> firstResult = executor.submit(() -> cache.acquire(32113, 37, 32113, 37, 7, () -> {
                firstEntered.countDown();
                await(releaseFirst);
                return first;
            }));
            assertTrue(firstEntered.await(5L, TimeUnit.SECONDS));
            Future<ObjectSourcePlan> secondResult = executor.submit(() -> cache.acquire(32667, 37, 32667, 37, 7, () -> second));

            assertSame(second, secondResult.get(3L, TimeUnit.SECONDS));
            releaseFirst.countDown();
            assertSame(first, firstResult.get(5L, TimeUnit.SECONDS));
        } finally {
            releaseFirst.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    public void tryAcquireReportsBusySourcesWithoutConsumingThem() throws Exception {
        ObjectSourcePlanCache cache = limited(1024L * 1024L);
        ObjectSourcePlan plan = planTouching(new int[]{0, 0}, new int[]{1, 0});
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger builds = new AtomicInteger();
        ExecutorService executor = Executors.newFixedThreadPool(1);
        try {
            Future<ObjectSourcePlan> owner = executor.submit(() -> cache.acquire(0, 0, 0, 0, 7, () -> {
                builds.incrementAndGet();
                entered.countDown();
                await(release);
                return plan;
            }));
            assertTrue(entered.await(5L, TimeUnit.SECONDS));

            assertSame(ObjectSourcePlanCache.BUSY, cache.tryAcquire(0, 0, 1, 0, 7, () -> {
                builds.incrementAndGet();
                return plan;
            }));
            ObjectSourcePlan unrelated = planTouching(new int[]{5, 5});
            assertSame(unrelated, cache.tryAcquire(5, 5, 5, 5, 7, () -> unrelated));
            release.countDown();
            assertSame(plan, owner.get(5L, TimeUnit.SECONDS));

            assertSame(plan, cache.tryAcquire(0, 0, 1, 0, 7, () -> {
                builds.incrementAndGet();
                return plan;
            }));
            assertEquals(1, builds.get());
            assertEquals(2L, cache.stats().drained());
        } finally {
            release.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    public void concurrentDestinationsShareOneSourceBuild() throws Exception {
        ObjectSourcePlanCache cache = limited(1024L * 1024L);
        int[][] touched = new int[8][];
        for (int index = 0; index < touched.length; index++) {
            touched[index] = new int[]{index - 4, -7};
        }
        ObjectSourcePlan expected = planTouching(touched);
        AtomicInteger builds = new AtomicInteger();
        CountDownLatch ready = new CountDownLatch(8);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(8);
        List<Future<ObjectSourcePlan>> futures = new ArrayList<>();
        try {
            for (int index = 0; index < 8; index++) {
                int destinationX = index - 4;
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    assertTrue(start.await(5L, TimeUnit.SECONDS));
                    return cache.acquire(4, -7, destinationX, -7, 7, () -> {
                        builds.incrementAndGet();
                        return expected;
                    });
                }));
            }
            assertTrue(ready.await(5L, TimeUnit.SECONDS));
            start.countDown();
            for (Future<ObjectSourcePlan> future : futures) {
                assertSame(expected, future.get(5L, TimeUnit.SECONDS));
            }
        } finally {
            executor.shutdownNow();
        }

        assertEquals(1, builds.get());
        assertEquals(1L, cache.stats().drained());
    }

    @Test
    public void oversizedPlansAreServedWithoutRetention() {
        ObjectSourcePlan large = planTouching(new int[]{0, 0}, new int[]{1, 0});
        ObjectSourcePlanCache cache = limited(large.estimatedRetainedBytes());
        AtomicInteger builds = new AtomicInteger();

        assertSame(large, cache.acquire(0, 0, 0, 0, 7, () -> {
            builds.incrementAndGet();
            return large;
        }));
        assertEquals(0L, cache.estimatedSize());
        assertSame(large, cache.acquire(0, 0, 1, 0, 7, () -> {
            builds.incrementAndGet();
            return large;
        }));
        assertEquals(2, builds.get());
    }

    @Test
    public void cacheEvictsByRetainedBytesAndCanBeCleared() {
        ObjectSourcePlan first = planTouching(new int[]{0, 0}, new int[]{9, 9});
        ObjectSourcePlan second = planTouching(new int[]{1, 0}, new int[]{9, 9});
        ObjectSourcePlanCache cache = limited(first.estimatedRetainedBytes() + 256L);

        cache.acquire(0, 0, 0, 0, 7, () -> first);
        cache.acquire(1, 0, 1, 0, 7, () -> second);

        assertEquals(1L, cache.estimatedSize());
        cache.clear();
        assertEquals(0L, cache.estimatedSize());
    }

    @Test
    public void clearingPendingWorkKeepsNewGenerationIsolated() throws Exception {
        ObjectSourcePlanCache cache = limited(4096L);
        ObjectSourcePlan old = planTouching(new int[]{7, 8});
        ObjectSourcePlan replacement = planTouching(new int[]{7, 8});
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
            Future<ObjectSourcePlan> first = executor.submit(() -> cache.acquire(7, 8, 7, 8, 7, () -> {
                entered.countDown();
                await(release);
                return old;
            }));
            try {
                assertTrue(entered.await(5L, TimeUnit.SECONDS));
                cache.clear();
                assertSame(replacement, cache.acquire(7, 8, 7, 8, 7, () -> replacement));
            } finally {
                release.countDown();
            }
            assertSame(old, first.get(5L, TimeUnit.SECONDS));
            assertSame(old, cache.acquire(7, 8, 7, 8, 7, () -> old));
        }
    }

    @Test
    public void waitingForkJoinWorkerAllowsQueuedDependencyToRun() throws Exception {
        ObjectSourcePlanCache cache = limited(4096L);
        ObjectSourcePlan expected = planTouching(new int[]{7, 8}, new int[]{8, 8});
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch waiting = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        try (ExecutorService owner = Executors.newSingleThreadExecutor();
             ForkJoinPool pool = new ForkJoinPool(1)) {
            Future<ObjectSourcePlan> first = owner.submit(() -> cache.acquire(7, 8, 7, 8, 7, () -> {
                entered.countDown();
                await(release);
                return expected;
            }));
            try {
                assertTrue(entered.await(5L, TimeUnit.SECONDS));
                Future<ObjectSourcePlan> second = pool.submit(() -> {
                    waiting.countDown();
                    return cache.acquire(7, 8, 8, 8, 7, () -> { throw new AssertionError("Duplicate build"); });
                });
                assertTrue(waiting.await(5L, TimeUnit.SECONDS));
                pool.submit(release::countDown).get(5L, TimeUnit.SECONDS);
                assertSame(expected, first.get(5L, TimeUnit.SECONDS));
                assertSame(expected, second.get(5L, TimeUnit.SECONDS));
            } finally {
                release.countDown();
            }
        }
    }

    @Test
    public void failedAndMissingBuildsAreRetryableAndRecursionFailsImmediately() {
        ObjectSourcePlanCache cache = limited(4096L);
        IllegalArgumentException failure = new IllegalArgumentException("Build failed");
        assertSame(failure, assertThrows(IllegalArgumentException.class,
                () -> cache.acquire(7, 8, 7, 8, 7, () -> { throw failure; })));
        assertThrows(NullPointerException.class, () -> cache.acquire(7, 8, 7, 8, 7, () -> null));
        assertThrows(IllegalStateException.class, () -> cache.acquire(7, 8, 7, 8, 7,
                () -> cache.acquire(7, 8, 7, 8, 7, () -> planTouching(new int[]{7, 8}))));
        ObjectSourcePlan expected = planTouching(new int[]{7, 8});
        assertSame(expected, cache.acquire(7, 8, 7, 8, 7, () -> expected));
    }

    @Test
    public void participantReportsRetainedBytesAndShrinksUnderALowerLimit() {
        ObjectSourcePlanCache cache = limited(1024L * 1024L);
        for (int source = 0; source < 8; source++) {
            ObjectSourcePlan plan = planTouching(new int[]{source, 0}, new int[]{9, 9});
            cache.acquire(source, 0, source, 0, 7, () -> plan);
        }
        MemoryBudget.Participant participant = cache.participant();
        long retained = participant.weightBytes();
        assertTrue(retained > 0L);
        assertEquals(8L, cache.estimatedSize());
        assertEquals(8L, participant.meter().misses());

        participant.limit(retained / 2L);

        assertTrue(participant.weightBytes() <= retained / 2L);
        assertTrue(cache.estimatedSize() < 8L);
        assertEquals(retained / 2L, cache.stats().limitBytes());
    }

    @Test
    public void retainedLookupsCountAsHits() {
        ObjectSourcePlanCache cache = limited(1024L * 1024L);
        ObjectSourcePlan plan = planTouching(new int[]{0, 0}, new int[]{1, 0});
        cache.acquire(0, 0, 0, 0, 7, () -> plan);
        cache.acquire(0, 0, 1, 0, 7, () -> plan);
        assertEquals(1L, cache.participant().meter().hits());
        assertEquals(1L, cache.participant().meter().misses());
    }

    @Test
    public void clearingKeepsTheCurrentLimit() {
        ObjectSourcePlanCache cache = limited(4096L);
        cache.clear();
        assertEquals(4096L, cache.stats().limitBytes());
    }

    @Test
    public void sourcesThatDoNotReachTheChunkAreNeverPlanned() {
        ObjectSourcePlanCache cache = limited(1024L * 1024L);
        Set<String> planned = new TreeSet<>();
        MantleWriter writer = writer();
        // One chunk that reaches its neighbours, one that reaches two chunks away, one that places nothing. The others keep to themselves.
        ObjectSourcePlanCache.ChunksReached reaches = (x, z) -> z != 0 ? 0 : switch (x) {
            case 1 -> 1;
            case 2 -> 2;
            case -1 -> ObjectSourcePlanCache.NOWHERE;
            default -> 0;
        };

        cache.write(writer, 0, 0, 48, reaches, false, (placer, x, z) -> planned.add(x + "," + z));
        assertEquals(Set.of("0,0", "1,0", "2,0"), planned);
        assertEquals(3L, cache.stats().lookups());

        cache.write(writer, -1, 0, 48, reaches, false, (placer, x, z) -> planned.add(x + "," + z));
        assertEquals("nothing reaches it", 3, planned.size());
    }

    @Test
    public void aPlanIsDroppedOnceEveryChunkItReachesAskedForIt() {
        ObjectSourcePlanCache cache = limited(1024L * 1024L);
        MantleWriter writer = writer();
        ObjectSourcePlanCache.ChunksReached reaches = (x, z) -> x == 0 && z == 0 ? 1 : ObjectSourcePlanCache.NOWHERE;
        for (int x = -3; x <= 3; x++) {
            for (int z = -3; z <= 3; z++) {
                cache.write(writer, x, z, 48, reaches, false, (placer, sourceX, sourceZ) -> { });
            }
        }

        assertEquals(1L, cache.stats().builds());
        assertEquals(9L, cache.stats().lookups());
        assertEquals(1L, cache.stats().retired());
        assertEquals(0L, cache.estimatedSize());
    }

    @SuppressWarnings("unchecked")
    private static MantleWriter writer() {
        MantleWriter writer = mock(MantleWriter.class);
        Mantle<Matter> mantle = mock(Mantle.class);
        when(mantle.getWorldHeight()).thenReturn(64);
        when(writer.getMantle()).thenReturn(mantle);
        return writer;
    }

    static ObjectSourcePlanCache limited(long bytes) {
        return new ObjectSourcePlanCache("Source plans", ObjectContinuationBundle.Kind.BIOME, new MemoryBudget(() -> bytes));
    }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(10L, TimeUnit.SECONDS));
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(failure);
        }
    }

    private static ObjectSourcePlan planTouching(int[]... chunks) {
        List<ObjectDestinationTransaction.Mutation> mutations = new ArrayList<>();
        for (int[] chunk : chunks) {
            mutations.add(new ObjectDestinationTransaction.SetMutation(
                    new ObjectDestinationTransaction.DataKey(chunk[0] << 4, 4, chunk[1] << 4, String.class), "marker", false));
        }
        return new ObjectSourcePlan(mutations);
    }
}
