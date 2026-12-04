package art.arcane.iris.generation.hydrology.engine;

import art.arcane.iris.generation.hydrology.plan.HydrologyPlanCache;
import art.arcane.iris.generation.hydrology.plan.RegionKey;
import art.arcane.iris.generation.hydrology.plan.WindowKey;
import art.arcane.iris.generation.hydrology.raster.ChunkWaterRaster;
import art.arcane.iris.generation.hydrology.raster.WaterRole;
import art.arcane.iris.spi.LogLevel;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class HydrologyRuntimePrefetchTest extends HydrologyRuntimeSupport {
    private static final int PREVIEW_CAP = 64;

    @Test(timeout = 180_000L)
    public void chunksSharePrefetchAndRetryAfterEvictionOrFailure() {
        FakePlanners planners = new FakePlanners(settings());
        HydrologyPlanCache cache = spy(new HydrologyPlanCache(planners.settings, planners::region, planners::window,
                pool(planners, 2), () -> false));
        AtomicInteger prefetches = new AtomicInteger();
        doAnswer(invocation -> prefetches.incrementAndGet() == 2
                ? CompletableFuture.failedFuture(new IllegalStateException("prefetch failed")) : CompletableFuture.completedFuture(null))
                .when(cache).prepareWindowsAround(anyInt(), anyInt(), anyInt(), anyInt(), anyInt());
        AtomicLong evictions = new AtomicLong();
        doAnswer(invocation -> evictions.get()).when(cache).windowEvictions();
        HydrologyRuntime runtime = new HydrologyRuntime(planners.settings, cache, planners::natural, () -> false, planners.ticker::get);
        runtimes.add(runtime);
        runtime.raster(0, 0);
        runtime.raster(1, 0);
        assertEquals(1, prefetches.get());
        evictions.incrementAndGet();
        runtime.raster(2, 0);
        assertEquals(2, prefetches.get());
        runtime.raster(3, 0);
        assertEquals(3, prefetches.get());
        runtime.raster(4, 0);
        assertEquals(3, prefetches.get());
    }

    @Test(timeout = 180_000L)
    public void boundedPregenerationPrefetchesOnlyWindowsItsChunksNeed() {
        FakePlanners planners = new FakePlanners(settings());
        HydrologyPlanCache cache = spy(new HydrologyPlanCache(planners.settings, planners::region, planners::window,
                pool(planners, 2), () -> false));
        List<int[]> prepared = Collections.synchronizedList(new ArrayList<>());
        doAnswer(invocation -> {
            prepared.add(new int[]{invocation.getArgument(0), invocation.getArgument(1), invocation.getArgument(2), invocation.getArgument(3),
                    invocation.getArgument(4)});
            return CompletableFuture.completedFuture(null);
        }).when(cache).prepareWindowsAround(anyInt(), anyInt(), anyInt(), anyInt(), anyInt());
        HydrologyRuntime runtime = new HydrologyRuntime(planners.settings, cache, planners::natural, () -> false, planners.ticker::get);
        runtimes.add(runtime);
        int chunks = WindowKey.SIZE >> 4;
        HydrologyPregeneration pregeneration = runtime.openPregeneration();
        pregeneration.bound(0, 0, 1, 1);

        runtime.raster(0, 0);
        assertArrayEquals(new int[]{-chunks, -chunks, 3 * chunks - 1, 3 * chunks - 1, 0}, prepared.getLast());
        runtime.raster(chunks + 5, chunks + 5);
        assertArrayEquals(new int[]{-chunks, -chunks, 3 * chunks - 1, 3 * chunks - 1, 0}, prepared.getLast());
        runtime.raster(-3 * chunks, 0);
        assertArrayEquals(new int[]{-3 * chunks, 0, -3 * chunks, 0, 2}, prepared.getLast());

        pregeneration.close();
        runtime.raster(1, 1);
        assertArrayEquals(new int[]{1, 1, 1, 1, 2}, prepared.getLast());
    }

    @Test(timeout = 180_000L)
    public void preparePregenerationPlansRegionsInOrder() throws Exception {
        FakePlanners planners = new FakePlanners(settings());
        ExecutorService pool = pool(planners, 1);
        CountDownLatch blocker = block(pool);
        HydrologyRuntime runtime = runtime(planners, pool, () -> false);
        runtime.openPregeneration().prepare(List.of(new long[]{40L, 40L}, new long[]{-40L, -40L}));
        blocker.countDown();
        await(() -> planners.windowOrder().size() == 18, "both regions' windows planned");
        List<WindowKey> order = planners.windowOrder();
        for (int index = 0; index < 18; index++) {
            int expected = index < 9 ? 40 : -40;
            WindowKey key = order.get(index);
            assertTrue(index + " " + order, Math.abs(key.wx() - expected) <= 1 && Math.abs(key.wz() - expected) <= 1);
        }
        assertEquals(new WindowKey(40, 40), order.get(0));
    }

    @Test(timeout = 180_000L)
    public void closingAPregenerationWithdrawsItsQueuedWindows() throws Exception {
        FakePlanners planners = new FakePlanners(settings());
        ExecutorService pool = pool(planners, 1);
        CountDownLatch blocker = block(pool);
        HydrologyRuntime runtime = runtime(planners, pool, () -> false);
        HydrologyPregeneration pregeneration = runtime.openPregeneration();
        pregeneration.prepare(List.of(new long[]{40L, 40L}, new long[]{41L, 40L}));

        pregeneration.close();
        pregeneration.prepare(List.of(new long[]{-40L, -40L}));
        blocker.countDown();
        pool.submit(() -> null).get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        runtime.prepareWindowsAround(0, 0, 0, 0, 0).get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        pool.submit(() -> null).get(TIMEOUT_SECONDS, TimeUnit.SECONDS);

        assertEquals(List.of(new WindowKey(0, 0)), planners.windowOrder());
    }

    @Test(timeout = 180_000L)
    public void previewsNeverHoldMoreThanTheirCapOfPlanRequests() throws Exception {
        FakePlanners planners = new FakePlanners(settings());
        planners.gate = new CountDownLatch(1);
        HydrologyRuntime runtime = runtime(planners, pool(planners, 2), () -> false);
        for (int area = 0; area < 40; area++) {
            int x = area * 8 * WindowKey.SIZE;
            assertFalse(runtime.planPreview(x, 0, x + 255, 255).complete());
        }

        planners.gate.countDown();
        await(() -> !planners.windowOrder().isEmpty(), "capped preview windows planned");
        Thread.sleep(200L);
        int planned = planners.windowOrder().size();
        assertTrue("planned " + planned, planned > 0 && planned <= PREVIEW_CAP);
        HydrologyPlanPreview preview = runtime.planPreview(0, 0, 255, 255);
        for (int attempt = 0; attempt < 200 && !preview.complete(); attempt++) {
            Thread.sleep(25L);
            preview = runtime.planPreview(0, 0, 255, 255);
        }
        assertTrue("a released cap admits new previews", preview.complete());
        assertEquals(2, preview.ponds().size());
        assertEquals(2, preview.reaches().size());
    }

    @Test(timeout = 180_000L)
    public void aFailedRegionPreviewNeverBacksOffAWindowPreview() throws Exception {
        FakePlanners planners = new FakePlanners(settings(0, false));
        ExecutorService pool = pool(planners, 1);
        HydrologyRuntime runtime = runtime(planners, pool, () -> false);
        RegionKey failing = new RegionKey(5, 5);
        WindowKey collider = new WindowKey(-failing.rx() - 1, -failing.rz() - 1);
        planners.failingRegion = failing;
        int regionX = failing.rx() * RegionKey.SIZE + RegionKey.SIZE / 2;
        int regionZ = failing.rz() * RegionKey.SIZE + RegionKey.SIZE / 2;

        assertFalse(runtime.planPreview(regionX, regionZ, regionX + 255, regionZ + 255).complete());
        await(() -> planners.regionFailures.get() > 0, "the failing region preview planned");
        pool.submit(() -> null).get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        int windowX = collider.wx() * WindowKey.SIZE;
        int windowZ = collider.wz() * WindowKey.SIZE;
        HydrologyPlanPreview preview = runtime.planPreview(windowX, windowZ, windowX + 255, windowZ + 255);
        for (int attempt = 0; attempt < 400 && !preview.complete(); attempt++) {
            Thread.sleep(25L);
            preview = runtime.planPreview(windowX, windowZ, windowX + 255, windowZ + 255);
        }

        assertTrue(preview.complete());
        assertEquals(1, planners.windowCalls(collider));
    }

    @Test(timeout = 180_000L)
    public void rasterJobsDroppedByARefusingPoolReleaseTheirPreviewSlots() throws Exception {
        FakePlanners planners = new FakePlanners(settings(0, false));
        ExecutorService delegate = pool(planners, 1);
        RefusingPool pool = new RefusingPool(delegate);
        HydrologyRuntime runtime = runtime(planners, pool, () -> false);
        runtime.raster(0, 0);
        CountDownLatch blocker = block(delegate);

        assertTrue(runtime.rasterPreview(1, 0).provisional());
        pool.refusing.set(true);
        assertTrue(runtime.rasterPreview(2, 0).provisional());
        pool.refusing.set(false);
        blocker.countDown();
        ChunkWaterRaster first = runtime.rasterPreview(1, 0);
        ChunkWaterRaster second = runtime.rasterPreview(2, 0);
        for (int attempt = 0; attempt < 400 && (first.provisional() || second.provisional()); attempt++) {
            Thread.sleep(25L);
            first = runtime.rasterPreview(1, 0);
            second = runtime.rasterPreview(2, 0);
        }

        assertFalse("the job queued behind the refused one is requeued", first.provisional());
        assertFalse(second.provisional());
    }

    @Test(timeout = 180_000L)
    public void rasterPreviewQueuesNoPrefetchRing() throws Exception {
        FakePlanners planners = new FakePlanners(settings(1, false));
        HydrologyRuntime runtime = runtime(planners, () -> false);
        ChunkWaterRaster raster = runtime.rasterPreview(0, 0);
        for (int attempt = 0; attempt < 400 && raster.provisional(); attempt++) {
            Thread.sleep(25L);
            raster = runtime.rasterPreview(0, 0);
        }

        assertFalse(raster.provisional());
        Set<WindowKey> planned = new HashSet<>(planners.windowOrder());
        for (WindowKey key : planned) {
            assertTrue(key + " is outside the raster neighbourhood", Math.abs(key.wx()) <= 1 && Math.abs(key.wz()) <= 1);
        }
    }

    @Test(timeout = 180_000L)
    public void mainThreadSnapshotQueuesOneWorkerRasterWithoutSampling() throws Exception {
        FakePlanners planners = new FakePlanners(settings());
        AtomicBoolean main = new AtomicBoolean();
        HydrologyRuntime runtime = runtime(planners, main::get);
        runtime.prepareWindowsAround(0, 0, 0, 0, 1).get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        CountDownLatch rasterizing = new CountDownLatch(1);
        planners.naturalGate = rasterizing;

        main.set(true);
        for (int attempt = 0; attempt < 5; attempt++) {
            assertSame(ChunkWaterRaster.PROVISIONAL, runtime.rasterSnapshot(0, 0));
            assertSame(ChunkWaterRaster.PROVISIONAL, runtime.raster(0, 0));
        }
        assertEquals(0, planners.naturalSamplesOn(Thread.currentThread()));
        await(() -> planners.naturalSamples.get() > 0, "the queued worker raster to start sampling");
        rasterizing.countDown();
        await(() -> !runtime.rasterSnapshot(0, 0).provisional(), "the queued worker raster to land");
        ChunkWaterRaster landed = runtime.rasterSnapshot(0, 0);
        assertEquals(WaterRole.POND, landed.role(8, 8));
        assertSame(landed, runtime.raster(0, 0));
        assertEquals(1, planners.originSamples.get());
        assertEquals(0, planners.naturalSamplesOn(Thread.currentThread()));
    }

    @Test(timeout = 180_000L)
    public void queuedSnapshotRasterYieldsToLaterDemandedRaster() throws Exception {
        FakePlanners planners = new FakePlanners(settings(0, false));
        ExecutorService pool = pool(planners, 1);
        CountDownLatch blocker = block(pool);
        AtomicBoolean main = new AtomicBoolean(true);
        HydrologyRuntime runtime = runtime(planners, pool, main::get);
        assertSame(ChunkWaterRaster.PROVISIONAL, runtime.rasterSnapshot(20 * 32, 20 * 32));
        main.set(false);
        AtomicReference<ChunkWaterRaster> demanded = new AtomicReference<>();
        Thread worker = new Thread(() -> demanded.set(runtime.raster(0, 0)));
        worker.start();
        await(() -> worker.getState() == Thread.State.WAITING, "the demanded raster to wait for its plans");
        blocker.countDown();
        worker.join(TimeUnit.SECONDS.toMillis(TIMEOUT_SECONDS));
        assertNotNull(demanded.get());
        await(() -> planners.windowOrder().size() == 18, "the snapshot raster's windows");
        List<WindowKey> order = planners.windowOrder();
        for (int index = 0; index < 18; index++) {
            int centre = index < 9 ? 0 : 20;
            WindowKey key = order.get(index);
            assertTrue(index + " " + order, Math.abs(key.wx() - centre) <= 1 && Math.abs(key.wz() - centre) <= 1);
        }
        main.set(true);
        await(() -> !runtime.rasterSnapshot(20 * 32, 20 * 32).provisional(), "the snapshot raster to land");
    }

    @Test(timeout = 180_000L)
    public void demandedRasterPromotesTheSnapshotSlotsOfTheSameChunk() throws Exception {
        FakePlanners planners = new FakePlanners(settings(0, false));
        ExecutorService pool = pool(planners, 1);
        CountDownLatch blocker = block(pool);
        AtomicBoolean main = new AtomicBoolean(true);
        HydrologyRuntime runtime = runtime(planners, pool, main::get);
        assertSame(ChunkWaterRaster.PROVISIONAL, runtime.rasterSnapshot(0, 0));
        runtime.prepareWindowsAround(40 * 32, 40 * 32, 40 * 32, 40 * 32, 0);
        main.set(false);
        AtomicReference<ChunkWaterRaster> demanded = new AtomicReference<>();
        Thread worker = new Thread(() -> demanded.set(runtime.raster(0, 0)));
        worker.start();
        await(() -> worker.getState() == Thread.State.WAITING, "the demanded raster to wait for the snapshot's plans");
        blocker.countDown();
        worker.join(TimeUnit.SECONDS.toMillis(TIMEOUT_SECONDS));
        assertEquals(WaterRole.POND, demanded.get().role(8, 8));
        await(() -> planners.windowOrder().size() == 10, "the prefetched window");
        List<WindowKey> order = planners.windowOrder();
        for (int index = 0; index < 9; index++) {
            WindowKey key = order.get(index);
            assertTrue(index + " " + order, Math.abs(key.wx()) <= 1 && Math.abs(key.wz()) <= 1);
        }
        assertEquals(new WindowKey(40, 40), order.get(9));
        assertEquals(1, planners.windowCalls(new WindowKey(0, 0)));
    }

    @Test(timeout = 180_000L)
    public void snapshotFailuresBackOffForThirtySecondsWithBoundedLogs() throws Exception {
        try (EngineFixture.Environment environment = EngineFixture.environment()) {
            FakePlanners planners = new FakePlanners(settings(0, false));
            planners.failing.set(true);
            ExecutorService pool = pool(planners, 1);
            CountDownLatch blocker = block(pool);
            HydrologyRuntime runtime = runtime(planners, pool, () -> true);
            for (int chunk = 0; chunk < 20; chunk++) {
                assertSame(ChunkWaterRaster.PROVISIONAL, runtime.rasterSnapshot(chunk, 0));
            }
            blocker.countDown();
            settle(planners, pool, 9);
            assertEquals(1, planners.windowCalls(new WindowKey(0, 0)));
            verify(environment.platform, times(16)).reportError(anyString(), any(Throwable.class));

            planners.ticker.addAndGet(TimeUnit.SECONDS.toNanos(29L));
            for (int chunk = 0; chunk < 20; chunk++) {
                assertSame(ChunkWaterRaster.PROVISIONAL, runtime.rasterSnapshot(chunk, 0));
            }
            pool.submit(() -> null).get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            assertEquals(1, planners.windowCalls(new WindowKey(0, 0)));
            verify(environment.platform, times(16)).reportError(anyString(), any(Throwable.class));

            planners.ticker.addAndGet(TimeUnit.SECONDS.toNanos(2L));
            assertSame(ChunkWaterRaster.PROVISIONAL, runtime.rasterSnapshot(0, 0));
            settle(planners, pool, 10);
            assertEquals(2, planners.windowCalls(new WindowKey(0, 0)));
            verify(environment.platform, times(17)).reportError(anyString(), any(Throwable.class));
            verify(environment.platform).log(eq(LogLevel.WARN), argThat((String message) -> message.contains("4 more chunks")));
        }
    }

    @Test(timeout = 180_000L)
    public void demandedRasterReplansAndThrowsDuringSnapshotBackoff() throws Exception {
        try (EngineFixture.Environment environment = EngineFixture.environment()) {
            FakePlanners planners = new FakePlanners(settings(0, false));
            planners.failing.set(true);
            ExecutorService pool = pool(planners, 1);
            AtomicBoolean main = new AtomicBoolean(true);
            HydrologyRuntime runtime = runtime(planners, pool, main::get);
            assertSame(ChunkWaterRaster.PROVISIONAL, runtime.rasterSnapshot(0, 0));
            settle(planners, pool, 9);
            main.set(false);
            for (int attempt = 0; attempt < 3; attempt++) {
                try {
                    runtime.raster(0, 0);
                    fail("A demanded raster must fail while its plan fails");
                } catch (IllegalStateException expected) {
                    assertTrue(chain(expected), chain(expected).contains("window planner exploded"));
                }
            }
            assertEquals(4, planners.windowCalls(new WindowKey(0, 0)));
            verify(environment.platform, times(1)).reportError(anyString(), any(Throwable.class));
            main.set(true);
            assertSame(ChunkWaterRaster.PROVISIONAL, runtime.rasterSnapshot(0, 0));
            pool.submit(() -> null).get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            assertEquals(4, planners.windowCalls(new WindowKey(0, 0)));
            planners.failing.set(false);
            main.set(false);
            ChunkWaterRaster recovered = runtime.raster(0, 0);
            assertEquals(70, recovered.waterHead(8, 8));
            main.set(true);
            assertSame(recovered, runtime.rasterSnapshot(0, 0));
        }
    }

    @Test(timeout = 180_000L)
    public void demandedRasterOutranksNewerPrefetch() throws Exception {
        FakePlanners planners = new FakePlanners(settings(0, false));
        ExecutorService pool = pool(planners, 1);
        CountDownLatch blocker = block(pool);
        HydrologyRuntime runtime = runtime(planners, pool, () -> false);
        AtomicReference<ChunkWaterRaster> result = new AtomicReference<>();
        Thread worker = new Thread(() -> result.set(runtime.raster(0, 0)));
        worker.start();
        await(() -> worker.getState() == Thread.State.WAITING, "the raster to wait for its plans");
        runtime.prepareWindowsAround(40 * 32, 40 * 32, 40 * 32, 40 * 32, 0);
        blocker.countDown();
        worker.join(TimeUnit.SECONDS.toMillis(TIMEOUT_SECONDS));
        assertNotNull(result.get());
        await(() -> planners.windowOrder().size() == 10, "the prefetched window");
        List<WindowKey> order = planners.windowOrder();
        for (int index = 0; index < 9; index++) {
            WindowKey key = order.get(index);
            assertTrue(index + " " + order, Math.abs(key.wx()) <= 1 && Math.abs(key.wz()) <= 1);
        }
        assertEquals(new WindowKey(40, 40), order.get(9));
    }

    @Test(timeout = 180_000L)
    public void preparePregenerationRejectsTooManyRegions() throws Exception {
        FakePlanners planners = new FakePlanners(settings());
        ExecutorService pool = pool(planners, 1);
        HydrologyRuntime runtime = runtime(planners, pool, () -> false);
        List<long[]> order = new ArrayList<>();
        for (int index = 0; index < 4097; index++) {
            order.add(new long[]{index, 0L});
        }
        try {
            runtime.openPregeneration().prepare(order);
            fail("More than 4096 pregeneration regions must be rejected");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("4096"));
        }
        pool.submit(() -> null).get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        assertEquals(0, planners.windowOrder().size());
        assertEquals(0, planners.regionArrivals.get());
    }

    private static void settle(FakePlanners planners, ExecutorService pool, int windows) throws Exception {
        await(() -> planners.windowOrder().size() >= windows, windows + " planned windows");
        pool.submit(() -> null).get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
    }

    private static final class RefusingPool extends AbstractExecutorService {
        private final ExecutorService delegate;
        private final AtomicBoolean refusing = new AtomicBoolean();

        private RefusingPool(ExecutorService delegate) {
            this.delegate = delegate;
        }

        @Override
        public void execute(Runnable command) {
            if (refusing.get()) {
                throw new RejectedExecutionException("refusing pool");
            }
            delegate.execute(command);
        }

        @Override
        public void shutdown() {
            delegate.shutdown();
        }

        @Override
        public List<Runnable> shutdownNow() {
            return delegate.shutdownNow();
        }

        @Override
        public boolean isShutdown() {
            return delegate.isShutdown();
        }

        @Override
        public boolean isTerminated() {
            return delegate.isTerminated();
        }

        @Override
        public boolean awaitTermination(long timeout, TimeUnit unit) throws InterruptedException {
            return delegate.awaitTermination(timeout, unit);
        }
    }
}
