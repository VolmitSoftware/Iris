package art.arcane.iris;

import art.arcane.iris.RuntimeLifecycle.TeardownStage;
import org.junit.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RuntimeLifecycleTest {
    @Test
    public void eachTeardownStageIsClaimedOnceAndInOrder() {
        RuntimeLifecycle lifecycle = new RuntimeLifecycle();

        assertTrue(lifecycle.claim(TeardownStage.GENERATORS_DRAINED));
        assertFalse(lifecycle.claim(TeardownStage.GENERATORS_DRAINED));
        assertTrue(lifecycle.claim(TeardownStage.SERVICES_DISABLED));
        assertTrue(lifecycle.claim(TeardownStage.SHARED_RUNTIME_CLOSED));
        assertFalse(lifecycle.claim(TeardownStage.SERVICES_DISABLED));
        assertTrue(lifecycle.claim(TeardownStage.TERMINAL_CLEANUP_DONE));
        assertFalse(lifecycle.claim(TeardownStage.TERMINAL_CLEANUP_DONE));
    }

    @Test
    public void terminalCleanupClosesEveryEarlierStage() {
        RuntimeLifecycle lifecycle = new RuntimeLifecycle();
        lifecycle.claim(TeardownStage.GENERATORS_DRAINED);

        assertTrue(lifecycle.claim(TeardownStage.TERMINAL_CLEANUP_DONE));

        assertTrue(lifecycle.hasReached(TeardownStage.SHARED_RUNTIME_CLOSED));
        assertFalse(lifecycle.claim(TeardownStage.SERVICES_DISABLED));
        assertFalse(lifecycle.claim(TeardownStage.SHARED_RUNTIME_CLOSED));
    }

    @Test
    public void racingCallersClaimAStageExactlyOnce() throws Exception {
        RuntimeLifecycle lifecycle = new RuntimeLifecycle();
        int callers = 8;
        ExecutorService pool = Executors.newFixedThreadPool(callers);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Boolean>> claims = new ArrayList<>();
            for (int i = 0; i < callers; i++) {
                claims.add(pool.submit(() -> {
                    start.await();
                    return lifecycle.claim(TeardownStage.GENERATORS_DRAINED);
                }));
            }
            start.countDown();
            int winners = 0;
            for (Future<Boolean> claim : claims) {
                winners += claim.get(5L, TimeUnit.SECONDS) ? 1 : 0;
            }
            assertEquals(1, winners);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    public void aNewRuntimeCycleForgetsTheLastTeardown() {
        RuntimeLifecycle lifecycle = new RuntimeLifecycle();
        lifecycle.claim(TeardownStage.TERMINAL_CLEANUP_DONE);
        lifecycle.deferToServerStop();
        lifecycle.recordTeardownFailure();

        lifecycle.beginRuntimeCycle();

        assertFalse(lifecycle.hasReached(TeardownStage.GENERATORS_DRAINED));
        assertFalse(lifecycle.serverStopDeferred());
        assertFalse(lifecycle.teardownFailed());
        assertTrue(lifecycle.claim(TeardownStage.GENERATORS_DRAINED));
    }

    @Test
    public void thePostStopFinisherStartsOnceAndOnlyForADeferredTeardown() {
        RuntimeLifecycle lifecycle = new RuntimeLifecycle();
        assertFalse(lifecycle.claimPostStopFinisher());

        lifecycle.deferToServerStop();
        lifecycle.deferToServerStop();

        assertTrue(lifecycle.claimPostStopFinisher());
        assertFalse(lifecycle.claimPostStopFinisher());
        lifecycle.deferToServerStop();
        assertTrue(lifecycle.serverStopDeferred());
        assertFalse(lifecycle.claimPostStopFinisher());
    }

    @Test
    public void onlyADeferredTeardownWaitsForEveryGeneratorToClose() {
        RuntimeLifecycle lifecycle = new RuntimeLifecycle();
        assertFalse(lifecycle.teardownBlockedByUnfinishedDrain());

        lifecycle.deferToServerStop();
        assertTrue(lifecycle.teardownBlockedByUnfinishedDrain());

        lifecycle.recordGeneratorDrain(false);
        assertTrue(lifecycle.teardownBlockedByUnfinishedDrain());

        lifecycle.recordGeneratorDrain(true);
        assertFalse(lifecycle.teardownBlockedByUnfinishedDrain());
    }

    @Test
    public void everyEnableStartsWithoutTheLastOutcome() {
        RuntimeLifecycle lifecycle = new RuntimeLifecycle();
        lifecycle.markEnableFailed();
        assertTrue(lifecycle.enableFailed());

        lifecycle.beginEnable();
        assertFalse(lifecycle.enableFailed());

        lifecycle.markRestartingAtStartupBoundary();
        assertTrue(lifecycle.restartingAtStartupBoundary());
        assertFalse(lifecycle.enableFailed());

        lifecycle.beginEnable();
        lifecycle.markEnabled();
        assertFalse(lifecycle.restartingAtStartupBoundary());
        assertFalse(lifecycle.enableFailed());
    }
}
