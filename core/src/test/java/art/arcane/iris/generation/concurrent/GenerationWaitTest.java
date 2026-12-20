package art.arcane.iris.generation.concurrent;

import org.junit.Test;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertNotSame;

public class GenerationWaitTest {
    @Test
    public void planWaitDoesNotRunQueuedChunkOnItsOwnStack() throws Exception {
        verifyWorker(false);
    }

    @Test
    public void sharedBuildWaitDoesNotRunQueuedChunkOnItsOwnStack() throws Exception {
        verifyWorker(true);
    }

    private static void verifyWorker(boolean join) throws Exception {
        try (ForkJoinPool pool = new ForkJoinPool(1)) {
            CompletableFuture<Thread> plan = new CompletableFuture<>();
            try {
                pool.submit(() -> {
                    Thread owner = Thread.currentThread();
                    CompletableFuture.runAsync(() -> plan.complete(Thread.currentThread()), pool);
                    if (join) {
                        GenerationWait.beforeJoin(plan);
                        assertNotSame(owner, plan.join());
                    } else {
                        GenerationWait.beforeGet(plan);
                        assertNotSame(owner, plan.get());
                    }
                    return null;
                }).get(5, TimeUnit.SECONDS);
            } finally {
                plan.cancel(false);
            }
        }
    }
}
