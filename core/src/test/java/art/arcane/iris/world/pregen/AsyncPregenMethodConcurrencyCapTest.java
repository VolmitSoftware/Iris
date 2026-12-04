package art.arcane.iris.world.pregen;

import org.junit.Test;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class AsyncPregenMethodConcurrencyCapTest {
    @Test
    public void outstandingChunksReserveHeapForGenerationDependencies() {
        assertEquals(16, PregenConcurrency.heapLimitedConcurrency(256, 4L << 30));
        assertEquals(32, PregenConcurrency.heapLimitedConcurrency(256, 8L << 30));
        assertEquals(64, PregenConcurrency.heapLimitedConcurrency(256, 16L << 30));
        assertEquals(8, PregenConcurrency.heapLimitedConcurrency(8, 16L << 30));
        assertEquals(1, PregenConcurrency.heapLimitedConcurrency(256, 0L));
        assertEquals(256, PregenConcurrency.heapLimitedConcurrency(256, Long.MAX_VALUE));
    }

    @Test
    public void retainedChunksAreBudgetedAtOneMegabyteOfHeapEach() {
        assertEquals(8192, PregenConcurrency.retentionCapacity(8L << 30));
        assertEquals(16384, PregenConcurrency.retentionCapacity(16L << 30));
        assertEquals(0, PregenConcurrency.retentionCapacity(0L));
        assertEquals(Integer.MAX_VALUE, PregenConcurrency.retentionCapacity(Long.MAX_VALUE));
    }

    @Test
    public void pregenWorkerTargetExpandsOnlyOptedInHighHeapJobs() {
        assertEquals(16, PregenConcurrency.pregenWorkerThreadTarget(16, (16L << 30) - 1L, true));
        assertEquals(32, PregenConcurrency.pregenWorkerThreadTarget(16, 16L << 30, true));
        assertEquals(32, PregenConcurrency.pregenWorkerThreadTarget(24, 16L << 30, true));
        assertEquals(64, PregenConcurrency.pregenWorkerThreadTarget(64, 16L << 30, true));
        assertEquals(16, PregenConcurrency.pregenWorkerThreadTarget(16, 32L << 30, false));
        assertEquals(2, PregenConcurrency.pregenWorkerThreadTarget(1, 8L << 30, true));
        assertEquals(Integer.MAX_VALUE, PregenConcurrency.pregenWorkerThreadTarget(Integer.MAX_VALUE, Long.MAX_VALUE, true));
        int target = PregenConcurrency.pregenWorkerThreadTarget(16, 16L << 30, true);
        int workers = PregenConcurrency.resolvePaperLikeConcurrencyWorkerThreads(4, 16, target);
        assertEquals(32, workers);
        assertEquals(256, PregenConcurrency.computePaperLikeRecommendedCap(workers));
        assertEquals(256, PregenConcurrency.computeInitialInFlightLimit(256, workers));
        assertEquals(48, PregenConcurrency.resolvePaperLikeConcurrencyWorkerThreads(48, 16, target));
        assertEquals(1, PregenConcurrency.selectConcurrencyCap(256, true));
    }

    @Test
    public void paperLikeRecommendedCapTracksWorkerThreads() {
        assertEquals(16, PregenConcurrency.computePaperLikeRecommendedCap(1));
        assertEquals(32, PregenConcurrency.computePaperLikeRecommendedCap(4));
        assertEquals(96, PregenConcurrency.computePaperLikeRecommendedCap(12));
        assertEquals(256, PregenConcurrency.computePaperLikeRecommendedCap(80));
        assertEquals(256, PregenConcurrency.computePaperLikeRecommendedCap(128));
    }

    @Test
    public void foliaRecommendedCapTracksWorkerThreads() {
        assertEquals(64, PregenConcurrency.computeFoliaRecommendedCap(1));
        assertEquals(96, PregenConcurrency.computeFoliaRecommendedCap(12));
        assertEquals(160, PregenConcurrency.computeFoliaRecommendedCap(20));
        assertEquals(192, PregenConcurrency.computeFoliaRecommendedCap(80));
    }

    @Test
    public void paperLikeConcurrencyUsesProvisionedWorkerPoolCapacity() {
        assertEquals(32, PregenConcurrency.resolvePaperLikeConcurrencyWorkerThreads(4, 16, 32));
        assertEquals(16, PregenConcurrency.resolvePaperLikeConcurrencyWorkerThreads(4, 16, 16));
        assertEquals(24, PregenConcurrency.resolvePaperLikeConcurrencyWorkerThreads(-1, 16, 24));
        assertEquals(16, PregenConcurrency.resolvePaperLikeConcurrencyWorkerThreads(-1, 16, 8));
        assertEquals(128, PregenConcurrency.computePaperLikeRecommendedCap(
                PregenConcurrency.resolvePaperLikeConcurrencyWorkerThreads(4, 16, 16)));
    }

    @Test
    public void foliaConcurrencyStillUsesBroaderRuntimeCapacity() {
        assertEquals(32, PregenConcurrency.resolveFoliaConcurrencyWorkerThreads(4, 16, 32));
        assertEquals(16, PregenConcurrency.resolveFoliaConcurrencyWorkerThreads(-1, 16, 12));
    }

    @Test
    public void strictSerialOverridesRecommendedConcurrencyCap() {
        assertEquals(1, PregenConcurrency.selectConcurrencyCap(128, true));
        assertEquals(128, PregenConcurrency.selectConcurrencyCap(128, false));
        assertEquals(1, PregenConcurrency.selectConcurrencyCap(0, false));
    }

    @Test
    public void coldStartFillsChunkStatusPipelineWithinHardCap() {
        assertEquals(1, PregenConcurrency.computeInitialInFlightLimit(1, 16));
        assertEquals(8, PregenConcurrency.computeInitialInFlightLimit(128, 1));
        assertEquals(128, PregenConcurrency.computeInitialInFlightLimit(128, 16));
        assertEquals(6, PregenConcurrency.computeInitialInFlightLimit(6, 16));
        assertEquals(64, PregenConcurrency.computeInitialInFlightLimit(64, 8));
        assertEquals(192, PregenConcurrency.computeInitialInFlightLimit(192, 64));
        assertEquals(256, PregenConcurrency.computeInitialInFlightLimit(256, Integer.MAX_VALUE));
        assertEquals(8, PregenConcurrency.computeInitialInFlightLimit(128, Integer.MIN_VALUE));
        assertEquals(1, PregenConcurrency.computeInitialInFlightLimit(0, 16));
    }

    @Test
    public void adaptiveRecoveryGrowsWithoutSubmittingColdWaves() {
        assertEquals(17, PregenConcurrency.nextAdaptiveInFlightLimit(16, 128));
        assertEquals(128, PregenConcurrency.nextAdaptiveInFlightLimit(128, 128));
        assertEquals(1, PregenConcurrency.nextAdaptiveInFlightLimit(0, 0));
    }

    @Test
    public void slowRequestObservationDoesNotCompleteOrReplacePendingFuture() {
        CompletableFuture<String> request = new CompletableFuture<>();
        AtomicInteger slowRequests = new AtomicInteger();

        CompletableFuture<String> observed = AsyncPregenMethod.observeSlowRequest(
                request,
                Runnable::run,
                slowRequests::incrementAndGet);

        assertSame(request, observed);
        assertFalse(request.isDone());
        assertEquals(1, slowRequests.get());
        request.complete("generated");
        assertEquals("generated", observed.join());
    }

    @Test
    public void slowRequestObservationIgnoresCompletedFuture() {
        CompletableFuture<String> request = CompletableFuture.completedFuture("generated");
        AtomicInteger slowRequests = new AtomicInteger();

        AsyncPregenMethod.observeSlowRequest(request, Runnable::run, slowRequests::incrementAndGet);

        assertEquals(0, slowRequests.get());
        assertEquals("generated", request.join());
    }

    @Test
    public void closeDrainWaitsPastWarningIntervalsUntilEveryPermitReturns() throws Exception {
        PregenAdmissionGate gate = new PregenAdmissionGate(2, 5L, System::currentTimeMillis);
        assertNotNull(gate.admit(() -> false, () -> false));
        assertNotNull(gate.admit(() -> false, () -> false));
        AtomicInteger warnings = new AtomicInteger();
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            Future<PregenAdmissionGate.Drain> drain = executor.submit(() -> gate.awaitDrain(
                    10L,
                    TimeUnit.MILLISECONDS,
                    5L,
                    TimeUnit.SECONDS,
                    warnings::incrementAndGet
            ));

            while (warnings.get() == 0) {
                Thread.onSpinWait();
            }
            gate.release();
            gate.release();

            PregenAdmissionGate.Drain result = drain.get(1L, TimeUnit.SECONDS);
            assertTrue(result.drained());
            assertFalse(result.interrupted());
            assertTrue(warnings.get() > 0);
            assertEquals(2, gate.availablePermits());
        } finally {
            executor.shutdownNow();
        }
    }
}
