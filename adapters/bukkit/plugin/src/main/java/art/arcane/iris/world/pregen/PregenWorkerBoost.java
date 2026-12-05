package art.arcane.iris.world.pregen;

import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.spi.TaskBoundary;
import art.arcane.iris.world.lifecycle.WorldLifecycleService;
import art.arcane.volmlib.nativelib.terrain.NativeWorkerPool;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Raises the native chunk worker pool while pregenerations run and restores its original size when the last one
 * ends. The original size is recorded once and the holder count is shared, so a dying job whose close lands after
 * its replacement started cannot shrink the pool under the live job.
 */
final class PregenWorkerBoost {
    private static final AtomicInteger ORIGINAL_THREAD_COUNT = new AtomicInteger();
    private static final AtomicInteger BOOST_HOLDERS = new AtomicInteger();
    private static final String POOL_UNAVAILABLE = "The native chunk worker pool could not be resized.";

    private PregenWorkerBoost() {
    }

    static synchronized void acquire(int targetThreads) {
        if (targetThreads < 1) {
            throw new IllegalArgumentException("Worker thread target must be positive");
        }
        BOOST_HOLDERS.incrementAndGet();
        increaseWorkerThreads(targetThreads);
    }

    static synchronized void release() {
        if (BOOST_HOLDERS.get() == 0 || BOOST_HOLDERS.decrementAndGet() > 0) {
            return;
        }
        resetWorkerThreads();
    }

    static NativeWorkerPool workerPool() {
        return Objects.requireNonNull(WorldLifecycleService.get().capabilities().nativeRuntime(),
                "Native world runtime is unavailable").workers();
    }

    private static void increaseWorkerThreads(int targetThreads) {
        boolean raised = TaskBoundary.run("Failed to raise the chunk worker pool to " + targetThreads + " threads",
                () -> raisePool(targetThreads));
        if (raised) {
            return;
        }
        IrisLogging.warn("Failed to increase worker threads, if you are on paper or a fork of it please increase it manually to " + targetThreads);
        IrisLogging.warn("For more information see https://docs.papermc.io/paper/reference/global-configuration#chunk_system_worker_threads");
    }

    private static void raisePool(int targetThreads) {
        try {
            NativeWorkerPool pool = workerPool();
            int threads = pool.threadCount();
            if (threads >= targetThreads) {
                return;
            }
            if (ORIGINAL_THREAD_COUNT.get() == 0) {
                ORIGINAL_THREAD_COUNT.set(threads);
            }
            pool.adjustThreadCount(targetThreads);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException(POOL_UNAVAILABLE, failure);
        }
    }

    private static void restorePool(int originalThreads) {
        try {
            workerPool().adjustThreadCount(originalThreads);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException(POOL_UNAVAILABLE, failure);
        }
        ORIGINAL_THREAD_COUNT.set(0);
    }

    private static void resetWorkerThreads() {
        int original = ORIGINAL_THREAD_COUNT.get();
        if (original == 0) {
            return;
        }
        TaskBoundary.run("Failed to reset worker threads", () -> restorePool(original));
    }
}
