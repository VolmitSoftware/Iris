package art.arcane.iris.generation.hydrology.engine;

import art.arcane.iris.generation.hydrology.plan.HydrologyPlanCache;
import art.arcane.iris.generation.hydrology.plan.WindowKey;
import art.arcane.iris.generation.hydrology.raster.ChunkWaterRaster;
import art.arcane.iris.generation.hydrology.raster.WaterRole;
import art.arcane.iris.generation.runtime.HydrologyPlanException;
import org.junit.Test;

import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class HydrologyRuntimeRasterTest extends HydrologyRuntimeSupport {
    @Test(timeout = 180_000L)
    public void rasterSnapshotReturnsProvisionalWhenCold() throws Exception {
        FakePlanners planners = new FakePlanners(settings());
        CountDownLatch gate = new CountDownLatch(1);
        planners.gate = gate;
        AtomicBoolean main = new AtomicBoolean();
        HydrologyRuntime runtime = runtime(planners, main::get);

        assertSame(ChunkWaterRaster.PROVISIONAL, runtime.rasterSnapshot(0, 0));
        main.set(true);
        assertSame(ChunkWaterRaster.PROVISIONAL, runtime.raster(0, 0));
        assertSame(ChunkWaterRaster.PROVISIONAL, runtime.rasterAt(5, 9));
        main.set(false);
        assertEquals(0, planners.naturalSamples.get());

        gate.countDown();
        await(() -> !runtime.rasterSnapshot(0, 0).provisional(), "snapshot after the plans land");
        ChunkWaterRaster ready = runtime.rasterSnapshot(0, 0);
        assertFalse(ready.empty());
        assertEquals(WaterRole.POND, ready.role(8, 8));
        main.set(true);
        assertSame(ready, runtime.raster(0, 0));
        assertTrue(planners.plannerThreads().stream().noneMatch(name -> name.equals(Thread.currentThread().getName())));
    }

    @Test(timeout = 180_000L)
    public void previewRevisionAdvancesOnlyWhenPlansOrRastersBecomeAvailable() throws Exception {
        FakePlanners planners = new FakePlanners(settings(0, false));
        ExecutorService pool = pool(planners, 1);
        HydrologyRuntime runtime = runtime(planners, pool, () -> false);
        CountDownLatch blocker = block(pool);
        CompletableFuture<Void> plans = runtime.prepareWindowsAround(0, 0, 0, 0, 1);

        assertEquals(0L, runtime.previewRevision());
        assertFalse(plans.isDone());
        blocker.countDown();
        plans.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        pool.submit(() -> { }).get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        long planned = runtime.previewRevision();
        assertTrue(planned > 0L);
        assertTrue(runtime.planPreview(0, 0, 15, 15).complete());
        assertEquals(planned, runtime.previewRevision());

        CountDownLatch rasterBlocker = block(pool);
        for (int repeat = 0; repeat < 100; repeat++) {
            assertTrue(runtime.rasterPreview(0, 0).provisional());
            assertEquals(planned, runtime.previewRevision());
        }
        rasterBlocker.countDown();
        await(() -> runtime.previewRevision() == planned + 1L, "raster publication advances preview readiness");
        ChunkWaterRaster ready = runtime.rasterPreview(0, 0);
        assertFalse(ready.provisional());
        for (int repeat = 0; repeat < 100; repeat++) {
            assertSame(ready, runtime.rasterPreview(0, 0));
            assertSame(ready, runtime.raster(0, 0));
            assertEquals(planned + 1L, runtime.previewRevision());
        }
        assertFalse(runtime.raster(1, 0).provisional());
        assertEquals(planned + 2L, runtime.previewRevision());
    }

    @Test(timeout = 180_000L)
    public void concurrentRasterPublicationAdvancesPreviewRevisionOnce() throws Exception {
        FakePlanners planners = new FakePlanners(settings(0, false));
        ExecutorService pool = pool(planners, 1);
        HydrologyRuntime runtime = runtime(planners, pool, () -> false);
        runtime.prepareWindowsAround(0, 0, 0, 0, 1).get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        pool.submit(() -> { }).get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        long planned = runtime.previewRevision();
        CountDownLatch gate = new CountDownLatch(1);
        planners.naturalGate = gate;
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread demand = new Thread(() -> {
            try {
                runtime.raster(0, 0);
            } catch (Throwable error) {
                failure.set(error);
            }
        });
        demand.start();
        try {
            await(() -> planners.naturalSamples.get() > 0, "demanded raster starts");
            assertTrue(runtime.rasterPreview(0, 0).provisional());
            await(() -> planners.naturalSamples.get() >= 2, "preview raster starts beside demand");
            assertEquals(planned, runtime.previewRevision());
        } finally {
            gate.countDown();
            demand.join(TimeUnit.SECONDS.toMillis(TIMEOUT_SECONDS));
        }
        pool.submit(() -> { }).get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        assertFalse(demand.isAlive());
        assertNull(failure.get());
        assertFalse(runtime.rasterPreview(0, 0).provisional());
        assertEquals(planned + 1L, runtime.previewRevision());
    }

    @Test(timeout = 180_000L)
    public void concurrentDemandsShareOneRasterBuild() throws Exception {
        FakePlanners planners = new FakePlanners(settings(0, false));
        HydrologyRuntime runtime = runtime(planners, () -> false);
        runtime.prepareWindowsAround(0, 0, 0, 0, 1).get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        CountDownLatch gate = new CountDownLatch(1);
        planners.naturalGate = gate;
        AtomicReference<ChunkWaterRaster> first = new AtomicReference<>();
        AtomicReference<ChunkWaterRaster> second = new AtomicReference<>();
        Thread leader = new Thread(() -> first.set(runtime.raster(0, 0)));
        Thread follower = new Thread(() -> second.set(runtime.raster(0, 0)));
        try {
            leader.start();
            await(() -> planners.naturalSamples.get() > 0, "the first demand starts sampling");
            follower.start();
            await(() -> follower.getState() == Thread.State.WAITING || follower.getState() == Thread.State.TIMED_WAITING,
                    "the second demand waits");
            assertEquals(0, planners.naturalSamplesOn(follower));
        } finally {
            gate.countDown();
            leader.join(TimeUnit.SECONDS.toMillis(TIMEOUT_SECONDS));
            follower.join(TimeUnit.SECONDS.toMillis(TIMEOUT_SECONDS));
        }
        assertFalse(first.get().provisional());
        assertSame(first.get(), second.get());
        assertEquals(0, planners.naturalSamplesOn(follower));
    }

    @Test(timeout = 180_000L)
    public void failedRasterDoesNotAdvancePreviewRevision() throws Exception {
        FakePlanners planners = new FakePlanners(settings(0, false));
        ExecutorService pool = pool(planners, 1);
        HydrologyPlanCache cache = new HydrologyPlanCache(planners.settings, planners::region, planners::window, pool, () -> false);
        HydrologyRuntime runtime = new HydrologyRuntime(planners.settings, cache, (x, z) -> {
            throw new IllegalStateException("terrain sampling failed");
        }, () -> false, planners.ticker::get);
        runtimes.add(runtime);
        runtime.prepareWindowsAround(0, 0, 0, 0, 1).get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        pool.submit(() -> { }).get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        long planned = runtime.previewRevision();

        assertThrows(HydrologyPlanException.class, () -> runtime.raster(0, 0));

        assertEquals(planned, runtime.previewRevision());
    }

    @Test(timeout = 180_000L)
    public void rasterCachedPerChunk() throws Exception {
        FakePlanners planners = new FakePlanners(settings());
        HydrologyRuntime runtime = runtime(planners, () -> false);

        ChunkWaterRaster first = runtime.raster(0, 0);
        assertFalse(first.provisional());
        assertFalse(first.empty());
        assertEquals(70, first.waterHead(8, 8));
        int sampled = planners.naturalSamples.get();
        assertTrue(sampled > 0);
        assertSame(first, runtime.raster(0, 0));
        assertSame(first, runtime.rasterAt(5, 9));
        assertSame(first, runtime.rasterSnapshot(0, 0));
        AtomicReference<ChunkWaterRaster> other = new AtomicReference<>();
        Thread thread = new Thread(() -> other.set(runtime.raster(0, 0)));
        thread.start();
        thread.join(TimeUnit.SECONDS.toMillis(TIMEOUT_SECONDS));
        assertSame(first, other.get());
        assertEquals(sampled, planners.naturalSamples.get());

        ChunkWaterRaster riverless = runtime.raster(25, 25);
        assertTrue(riverless.empty());
        assertFalse(riverless.provisional());
        assertSame(riverless, runtime.raster(25, 25));
        assertEquals(1, planners.windowCalls(new WindowKey(0, 0)));
    }

    @Test(timeout = 180_000L)
    public void plannerFailurePropagatesFromRaster() throws Exception {
        FakePlanners planners = new FakePlanners(settings());
        planners.failing.set(true);
        HydrologyRuntime runtime = runtime(planners, () -> false);
        try {
            runtime.raster(0, 0);
            fail("A failed plan must fail the raster");
        } catch (IllegalStateException expected) {
            assertTrue(chain(expected), chain(expected).contains("window planner exploded"));
        }
        planners.failing.set(false);
        assertEquals(70, runtime.raster(0, 0).waterHead(8, 8));
        runtime.close();
        try {
            runtime.raster(0, 0);
            fail("A closed runtime must not answer");
        } catch (CancellationException expected) {
            assertSame(ChunkWaterRaster.PROVISIONAL, runtime.rasterSnapshot(0, 0));
        }
    }

    @Test(timeout = 180_000L)
    public void cancellationPassesThroughPlannedRaster() throws Exception {
        FakePlanners planners = new FakePlanners(settings());
        CountDownLatch gate = new CountDownLatch(1);
        planners.gate = gate;
        HydrologyRuntime runtime = runtime(planners, () -> false);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread worker = new Thread(() -> {
            try {
                runtime.raster(0, 0);
            } catch (Throwable thrown) {
                failure.set(thrown);
            }
        });
        worker.start();
        await(() -> worker.getState() == Thread.State.WAITING, "the raster to wait for its plans");
        runtime.close();
        worker.join(TimeUnit.SECONDS.toMillis(TIMEOUT_SECONDS));
        gate.countDown();
        assertTrue(String.valueOf(failure.get()), failure.get() instanceof CancellationException);
    }
}
