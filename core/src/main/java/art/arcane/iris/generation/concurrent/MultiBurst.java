package art.arcane.iris.generation.concurrent;

import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.configuration.IrisSettings;
import art.arcane.volmlib.util.parallel.MultiBurstSupport;
import art.arcane.volmlib.util.math.M;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinWorkerThread;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntSupplier;

public class MultiBurst extends MultiBurstSupport {
    private static final long TIMEOUT = Long.getLong("iris.burst.timeout", 15000);
    public static final MultiBurst burst = new GenerationBurst("Iris", MultiBurstSupport::performanceProcessors);
    public static final MultiBurst ioBurst = new MultiBurst("Iris IO", () -> IrisSettings.get().getConcurrency().getIoParallelism());
    /**
     * Long-running planning, of hydrology tiles and of structure sites. Kept off {@link #burst} so a handful of twenty-second
     * plans never pin the workers that chunk generation's short stage and mantle tasks need.
     */
    public static final MultiBurst hydrology = new HydrologyBurst();
    private final AtomicInteger parallelismBaseline = new AtomicInteger();

    public MultiBurst(String name) {
        this(name, Thread.MIN_PRIORITY, () -> IrisSettings.get().getConcurrency().getParallelism());
    }

    public MultiBurst(String name, IntSupplier parallelism) {
        this(name, Thread.MIN_PRIORITY, parallelism);
    }

    public MultiBurst(String name, int priority, IntSupplier parallelism) {
        super(name, priority, parallelism, IrisSettings::getThreadCount, M::ms, IrisLogging::reportError, IrisLogging::info, IrisLogging::warn, TIMEOUT);
    }

    /**
     * Raises the pool's parallelism to at least {@code target} workers. Pregeneration fans every
     * chunk's stages and mantle windows into this pool while some tasks block on unmanaged waits,
     * so a pregeneration box wants more workers than cores. {@link #restoreParallelism()} puts it back.
     */
    public boolean raiseParallelism(int target) {
        if (!(service() instanceof ForkJoinPool pool) || target <= pool.getParallelism()) {
            return false;
        }
        parallelismBaseline.compareAndSet(0, pool.getParallelism());
        pool.setParallelism(target);
        return true;
    }

    /**
     * Returns the pool to the parallelism it had before the first {@link #raiseParallelism(int)} that took
     * effect. A pool that was never raised, or that is not a {@link ForkJoinPool}, is left alone.
     */
    public boolean restoreParallelism() {
        int baseline = parallelismBaseline.getAndSet(0);
        if (baseline <= 0 || !(service() instanceof ForkJoinPool pool) || pool.getParallelism() <= baseline) {
            return false;
        }

        try {
            pool.setParallelism(baseline);
        } catch (RuntimeException e) {
            IrisLogging.reportError("Iris could not return the burst pool to its pre-pregeneration parallelism of "
                    + baseline + "; it stays at " + pool.getParallelism() + ".", e);
            return false;
        }

        return true;
    }

    public int parallelism() {
        return service() instanceof ForkJoinPool pool ? pool.getParallelism() : -1;
    }

    public boolean ownsCurrentThread() {
        Thread thread = Thread.currentThread();
        if (!(thread instanceof ForkJoinWorkerThread worker)) {
            return false;
        }

        ExecutorService service = service();
        if (!(service instanceof ForkJoinPool pool)) {
            return false;
        }

        return worker.getPool() == pool;
    }

    public <T> CompletableFuture<T> completeValueAsync(Callable<T> task) {
        CompletableFuture<T> completion = new CompletableFuture<>();
        Future<?> submitted;
        try {
            submitted = service().submit(() -> {
                try {
                    completion.complete(task.call());
                } catch (Throwable exception) {
                    completion.completeExceptionally(exception);
                }
            });
        } catch (Throwable exception) {
            completion.completeExceptionally(exception);
            return completion;
        }
        completion.whenComplete((value, exception) -> {
            if (completion.isCancelled()) {
                submitted.cancel(true);
            }
        });
        return completion;
    }

    /**
     * Queues {@code work} on this pool. {@link Claim#join()} runs it on the waiting thread when no worker has started
     * it yet, so a waiter never needs a free worker, which a pool that cannot grow past its parallelism may not have.
     */
    public Claim claim(Runnable work) {
        Claim claim = new Claim(work);
        try {
            service().execute(claim::run);
        } catch (RejectedExecutionException rejected) {
            claim.run();
        }
        return claim;
    }

    public static final class Claim {
        private final Runnable work;
        private final AtomicBoolean claimed = new AtomicBoolean();
        private final CompletableFuture<Void> done = new CompletableFuture<>();

        private Claim(Runnable work) {
            this.work = work;
        }

        private void run() {
            if (!claimed.compareAndSet(false, true)) {
                return;
            }
            try {
                work.run();
                done.complete(null);
            } catch (Throwable failure) {
                done.completeExceptionally(failure);
            }
        }

        /**
         * Runs the work here unless a worker already started it, then waits for it.
         *
         * @throws java.util.concurrent.CompletionException wrapping the work's failure
         */
        public void join() {
            run();
            GenerationWait.beforeJoin(done);
            done.join();
        }
    }

    @Override
    public BurstExecutor burst(int estimate) {
        return new BurstExecutor(this::service, estimate);
    }

    @Override
    public BurstExecutor burst() {
        return burst(16);
    }

    @Override
    public BurstExecutor burst(boolean multicore) {
        BurstExecutor b = burst();
        b.setMulticore(multicore);
        return b;
    }

    public static void close(ExecutorService service) {
        MultiBurstSupport.close(service, M::ms, IrisLogging::info, IrisLogging::warn, IrisLogging::reportError, TIMEOUT);
    }

    /**
     * The chunk generation pool. It never grows past its parallelism: a worker that blocks waits in place instead of
     * the pool spawning a compensating worker. Compensation workers only retire once the whole pool goes idle, so
     * during a pregeneration they piled up and each one kept its own generation scratch alive. Raising or restoring
     * the parallelism moves the ceiling with it, since the pool allows no spares above whatever parallelism it has.
     */
    static final class GenerationBurst extends MultiBurst {
        GenerationBurst(String name, IntSupplier parallelism) {
            super(name, Thread.MIN_PRIORITY, parallelism);
        }

        @Override
        protected ForkJoinPool createPool(
                int parallelism,
                ForkJoinPool.ForkJoinWorkerThreadFactory factory,
                Thread.UncaughtExceptionHandler handler
        ) {
            return new ForkJoinPool(parallelism, factory, handler, true,
                    0, parallelism, 1, pool -> true, 60L, TimeUnit.SECONDS);
        }
    }

    static final class HydrologyBurst extends MultiBurst {
        HydrologyBurst() {
            super("Iris Hydrology", HydrologyBurst::plannerParallelism);
        }

        static int plannerParallelism() {
            return plannerParallelism(MultiBurstSupport.performanceProcessors(), Runtime.getRuntime().availableProcessors());
        }

        static int plannerParallelism(int performanceProcessors, int availableProcessors) {
            return Math.max(2, Math.min(Math.max(4, performanceProcessors), availableProcessors));
        }

        @Override
        protected ForkJoinPool createPool(
                int parallelism,
                ForkJoinPool.ForkJoinWorkerThreadFactory factory,
                Thread.UncaughtExceptionHandler handler
        ) {
            return new ForkJoinPool(parallelism, factory, handler, true,
                    0, Integer.MAX_VALUE, parallelism, null, 60L, TimeUnit.SECONDS);
        }
    }
}
