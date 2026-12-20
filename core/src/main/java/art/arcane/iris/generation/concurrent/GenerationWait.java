package art.arcane.iris.generation.concurrent;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;

/**
 * CompletableFuture.get/join can run another queued chunk on the waiting worker.
 * That chunk may need the very raster or structure the outer chunk is building.
 * Let the pool compensate without re-entering generation on this thread.
 */
public final class GenerationWait implements ForkJoinPool.ManagedBlocker {
    private final CountDownLatch ready = new CountDownLatch(1);

    private GenerationWait(CompletableFuture<?> future) {
        future.whenComplete((value, failure) -> ready.countDown());
    }

    public static void beforeGet(CompletableFuture<?> future) throws InterruptedException {
        if (!future.isDone() && ForkJoinTask.inForkJoinPool()) {
            ForkJoinPool.managedBlock(new GenerationWait(future));
        }
    }

    public static void beforeJoin(CompletableFuture<?> future) {
        if (future.isDone() || !ForkJoinTask.inForkJoinPool()) {
            return;
        }
        GenerationWait wait = new GenerationWait(future);
        boolean interrupted = false;
        try {
            while (!wait.isReleasable()) {
                try {
                    ForkJoinPool.managedBlock(wait);
                } catch (InterruptedException ignored) {
                    interrupted = true;
                }
            }
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    @Override
    public boolean block() throws InterruptedException {
        ready.await();
        return true;
    }

    @Override
    public boolean isReleasable() {
        return ready.getCount() == 0;
    }
}
