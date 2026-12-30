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
    public void additionalWorkerSlotsRequireBothHeapAndProcessors() {
        assertEquals(32, AsyncPregenMethod.pregenWorkerThreadTarget(32, 20L << 30, true));
        assertEquals(32, AsyncPregenMethod.pregenWorkerThreadTarget(24, 28L << 30, true));
        assertEquals(35, AsyncPregenMethod.pregenWorkerThreadTarget(28, 28L << 30, true));
        assertEquals(38, AsyncPregenMethod.pregenWorkerThreadTarget(32, 24L << 30, true));
        assertEquals(40, AsyncPregenMethod.pregenWorkerThreadTarget(32, 28L << 30, true));
        assertEquals(32, AsyncPregenMethod.pregenWorkerThreadTarget(32, 28L << 30, false));
        assertEquals(64, AsyncPregenMethod.pregenWorkerThreadTarget(64, 64L << 30, true));
    }

    @Test
    public void pregenWorkerTargetExpandsOnlyOptedInHighHeapJobs() {
        assertEquals(16, AsyncPregenMethod.pregenWorkerThreadTarget(16, (16L << 30) - 1L, true));
        assertEquals(32, AsyncPregenMethod.pregenWorkerThreadTarget(16, 16L << 30, true));
        assertEquals(32, AsyncPregenMethod.pregenWorkerThreadTarget(24, 16L << 30, true));
        assertEquals(64, AsyncPregenMethod.pregenWorkerThreadTarget(64, 16L << 30, true));
        assertEquals(16, AsyncPregenMethod.pregenWorkerThreadTarget(16, 32L << 30, false));
        assertEquals(2, AsyncPregenMethod.pregenWorkerThreadTarget(1, 8L << 30, true));
        assertEquals(Integer.MAX_VALUE, AsyncPregenMethod.pregenWorkerThreadTarget(Integer.MAX_VALUE, Long.MAX_VALUE, true));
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
                    () -> false,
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
