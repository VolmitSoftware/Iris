package art.arcane.iris.probe.cave;

import art.arcane.iris.generation.context.IrisContext;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.GenerationSessionLease;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.IntConsumer;

/** Worker threads that read one engine. */
public final class CaveWorkers implements AutoCloseable {
    private final ExecutorService executor;
    private final int threads;

    public CaveWorkers(int threads) {
        this.threads = threads;
        this.executor = Executors.newFixedThreadPool(threads);
    }

    public int threads() {
        return threads;
    }

    public ExecutorService executor() {
        return executor;
    }

    /** Runs {@code work} for every index below {@code count} with the engine bound to the thread. */
    public void each(Engine engine, int count, IntConsumer work) throws Exception {
        List<Callable<Void>> tasks = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            int item = index;
            tasks.add(() -> {
                try (GenerationSessionLease lease = engine.acquireGenerationLease("cave_census");
                     IrisContext.Scope ignored = IrisContext.open(engine, lease.sessionId(), null)) {
                    work.accept(item);
                }
                return null;
            });
        }
        await(executor.invokeAll(tasks));
    }

    public static <T> List<T> await(List<Future<T>> futures) throws Exception {
        List<T> results = new ArrayList<>(futures.size());
        for (Future<T> future : futures) {
            try {
                results.add(future.get());
            } catch (ExecutionException failure) {
                if (failure.getCause() instanceof Exception cause) {
                    throw cause;
                }
                throw failure;
            }
        }
        return results;
    }

    @Override
    public void close() throws InterruptedException {
        executor.shutdownNow();
        executor.awaitTermination(60L, TimeUnit.SECONDS);
    }
}
