package art.arcane.iris.world;

import art.arcane.iris.generation.hydrology.engine.HydrologyRuntime;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Ends one wait for chunks when generation stands still. New land can plan its rivers for minutes before the first chunk
 * arrives, so every plan and chunk the world finishes counts as progress, not only the awaited chunks.
 */
public final class GenerationStall {
    public static final long LIMIT_MINUTES = 5L;
    private static final long CHECK_MILLIS = 500L;

    private final LongSupplier chunks;
    private final Supplier<Engine> engine;
    private final LongSupplier nanos;
    private long progress;
    private long movedAt;

    /** @param chunks a number that rises with every awaited chunk that arrives */
    public GenerationStall(LongSupplier chunks, Supplier<Engine> engine) {
        this(chunks, engine, System::nanoTime);
    }

    public GenerationStall(LongSupplier chunks, Supplier<Engine> engine, LongSupplier nanos) {
        this.chunks = Objects.requireNonNull(chunks, "chunks");
        this.engine = Objects.requireNonNull(engine, "engine");
        this.nanos = Objects.requireNonNull(nanos, "nanos");
        progress = progress();
        movedAt = nanos.getAsLong();
    }

    public synchronized boolean reached() {
        long current = progress();
        long now = nanos.getAsLong();
        if (current != progress) {
            progress = current;
            movedAt = now;
        }
        return now - movedAt >= TimeUnit.MINUTES.toNanos(LIMIT_MINUTES);
    }

    /** Blocks until the work is done, or throws a {@link TimeoutException} once generation stands still. */
    public <T> T await(CompletableFuture<T> work) throws InterruptedException, ExecutionException, TimeoutException {
        while (true) {
            try {
                return work.get(CHECK_MILLIS, TimeUnit.MILLISECONDS);
            } catch (TimeoutException waiting) {
                if (reached()) {
                    throw failure();
                }
            }
        }
    }

    /** Fails the work with a {@link TimeoutException} once generation stands still. */
    public <T> CompletableFuture<T> watch(CompletableFuture<T> work) {
        CompletableFuture.delayedExecutor(CHECK_MILLIS, TimeUnit.MILLISECONDS).execute(() -> {
            if (work.isDone()) {
                return;
            }
            try {
                if (reached()) {
                    work.completeExceptionally(failure());
                } else {
                    watch(work);
                }
            } catch (Throwable failure) {
                work.completeExceptionally(failure);
            }
        });
        return work;
    }

    public static TimeoutException failure() {
        return new TimeoutException("Nothing was generated for " + LIMIT_MINUTES + " minutes.");
    }

    private long progress() {
        Engine active = engine.get();
        if (active == null) {
            return chunks.getAsLong();
        }
        IrisComplex complex = active.getComplex();
        HydrologyRuntime hydrology = complex == null ? null : complex.getHydrologyRuntime();
        return chunks.getAsLong() + active.getGenerated() + (hydrology == null ? 0L : hydrology.previewRevision());
    }
}
