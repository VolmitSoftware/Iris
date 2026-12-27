package art.arcane.iris.generation.concurrent;

import org.jetbrains.annotations.Nullable;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;
import java.util.function.LongSupplier;

/**
 * Knows whether chunk generation keeps every core busy. The server brings its own generating threads, so the state of
 * Iris's pools alone does not tell: a helper that starts while they fill the cores only takes the place of one of them.
 */
public final class GenerationCores {
    /** About 67 ms. A thread counts for one to two of them after a chunk, since the server goes on with that chunk or the next. */
    private static final int WINDOW_BITS = 26;
    /** A core that is free for less time is not worth waking a helper for. */
    private static final long BRIEF_WAIT_MS = 5L;
    private static final Long GENERATING = Long.MIN_VALUE;
    private static final GenerationCores MACHINE = new GenerationCores(
            Runtime.getRuntime().availableProcessors(),
            () -> MultiBurst.burst.activeWorkers() + MultiBurst.hydrology.activeWorkers(),
            () -> MultiBurst.burst.ownsCurrentThread() || MultiBurst.hydrology.ownsCurrentThread(),
            System::nanoTime);

    private final int cores;
    private final IntSupplier workers;
    private final BooleanSupplier worker;
    private final LongSupplier nanos;
    private final AtomicInteger generating = new AtomicInteger();
    private final AtomicInteger waiting = new AtomicInteger();
    private final AtomicReference<Between> between;
    /** {@link #GENERATING}, or the window in which the thread finished its last chunk. */
    private final ThreadLocal<Long> state = new ThreadLocal<>();
    private final Scope scope = this::finish;

    GenerationCores(int cores, IntSupplier workers, BooleanSupplier worker, LongSupplier nanos) {
        this.cores = cores;
        this.workers = workers;
        this.worker = worker;
        this.nanos = nanos;
        this.between = new AtomicReference<>(new Between(window(), 0, 0));
    }

    public static GenerationCores ofMachine() {
        return MACHINE;
    }

    /** Counts this thread until the scope closes. Null when it already counts, itself or as a worker of Iris's pools. */
    public @Nullable Scope generating() {
        Long finished = state.get();
        if (GENERATING.equals(finished) || worker.getAsBoolean()) {
            return null;
        }
        state.set(GENERATING);
        generating.incrementAndGet();
        if (finished != null) {
            long now = window();
            between.updateAndGet((Between threads) -> threads.at(now).plus(finished, -1));
        }
        return scope;
    }

    private void finish() {
        long now = window();
        state.set(now);
        between.updateAndGet((Between threads) -> threads.at(now).plus(now, 1));
        generating.decrementAndGet();
    }

    /** Waits for the latch. The core of a generating thread counts as free once that takes more than a moment. */
    public void await(CountDownLatch latch) throws InterruptedException {
        boolean idle = isIdle(latch);
        try {
            latch.await();
        } finally {
            stopWaiting(idle);
        }
    }

    /** Like {@link #await(CountDownLatch)}, but gives up after about the given time and returns false then. */
    public boolean await(CountDownLatch latch, long millis) throws InterruptedException {
        boolean idle = isIdle(latch);
        try {
            return latch.await(millis, TimeUnit.MILLISECONDS);
        } finally {
            stopWaiting(idle);
        }
    }

    private boolean isIdle(CountDownLatch latch) throws InterruptedException {
        if (!GENERATING.equals(state.get()) || latch.await(BRIEF_WAIT_MS, TimeUnit.MILLISECONDS)) {
            return false;
        }
        waiting.incrementAndGet();
        return true;
    }

    private void stopWaiting(boolean idle) {
        if (idle) {
            waiting.decrementAndGet();
        }
    }

    boolean hasFree() {
        int busy = generating.get() - waiting.get() + workers.getAsInt();
        return busy < cores && busy + between.get().at(window()).threads() < cores;
    }

    private long window() {
        return nanos.getAsLong() >> WINDOW_BITS;
    }

    /** The threads that finished a chunk in a window or the one before it and have not begun another. */
    private record Between(long window, int now, int before) {
        private Between at(long current) {
            if (current <= window) {
                return this;
            }
            return new Between(current, 0, current == window + 1 ? now : 0);
        }

        private Between plus(long finished, int threads) {
            if (finished == window) {
                return new Between(window, now + threads, before);
            }
            return finished == window - 1 ? new Between(window, now, before + threads) : this;
        }

        private int threads() {
            return now + before;
        }
    }

    @FunctionalInterface
    public interface Scope extends AutoCloseable {
        @Override
        void close();
    }
}
