package art.arcane.iris.world.pregen;

import art.arcane.iris.generation.memory.HeapHeadroomMonitor;
import art.arcane.iris.generation.memory.HeapSetpoint;
import art.arcane.iris.spi.IrisLogging;

import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/**
 * Sets how many pregen chunks may be in flight by climbing toward the highest completion rate, starting from one
 * lattice pass of a region, the chunks whose mantle work can run side by side. Completions arrive in bursts that follow
 * a region's lattice passes rather than the limit, so after every change the controller waits until as many chunks have
 * completed as were in flight on either side of it, then measures a window of at least that many chunks and at least one
 * region of them. A window's rate only counts as higher or lower than the last one when the gap is wider than the two
 * windows' standard errors, taken from the spread of their per-collection rates; anything closer holds the limit.
 *
 * <p>While the limit is the bottleneck it doubles as long as each window is measurably faster. The first window that
 * is measurably slower halves it and starts a step of half the new limit; a window that is neither stops doubling where
 * it is. From then on the limit moves by that step, keeps its direction while windows get faster, doubles the step from
 * the second faster window in a row and halves it on each reversal. A window whose collector pause time is over the
 * collector's own target and still rising steps back the same way. A full collection halves the limit once until the
 * chunks admitted before it have completed, then doubles again while windows get measurably faster, up to the limit
 * the collection cut.
 */
public final class PregenConcurrencyController implements HeapHeadroomMonitor.Listener {
    private static final long CUT_LOG_INTERVAL_MS = TimeUnit.SECONDS.toMillis(30L);

    private final int ceiling;
    private final int windowChunks;
    private final double gcTimeShare;
    private final LongSupplier clock;
    private final Runnable onChange;
    private final AtomicBoolean saturated = new AtomicBoolean();
    private final AtomicLong completedChunks = new AtomicLong();
    private final AtomicLong lastCutLogAt = new AtomicLong(Long.MIN_VALUE);
    private final AtomicInteger cuts = new AtomicInteger();
    private final AtomicInteger increases = new AtomicInteger();
    private final AtomicInteger decreases = new AtomicInteger();
    private final AtomicInteger highestLimit = new AtomicInteger();
    private volatile int limit;
    private long cutSettlesAt = Long.MIN_VALUE;
    private boolean slowStart = true;
    private int recoveryCeiling = Integer.MAX_VALUE;
    private int step = 1;
    private int direction = 1;
    private int improvedInARow;
    private double lastRate = Double.NaN;
    private double lastRateError;
    private double lastPauseShare;
    private boolean windowOpen;
    private long settlesAt;
    private long windowStartMs;
    private long windowStartChunks;
    private long windowPauseMs;
    private long intervalStartMs;
    private long intervalStartChunks;
    private int intervals;
    private double intervalRateSum;
    private double intervalRateSquares;

    public PregenConcurrencyController(int ceiling, int initialLimit, int windowChunks, double gcTimeShare, LongSupplier clock,
                                       Runnable onChange) {
        if (ceiling < 1) {
            throw new IllegalArgumentException("Pregen concurrency ceiling must be positive");
        }
        if (!(gcTimeShare > 0D)) {
            throw new IllegalArgumentException("Collector time share must be positive: " + gcTimeShare);
        }
        this.ceiling = ceiling;
        this.windowChunks = Math.max(1, windowChunks);
        this.gcTimeShare = gcTimeShare;
        this.clock = Objects.requireNonNull(clock, "Clock");
        this.onChange = Objects.requireNonNull(onChange, "Change callback");
        this.limit = Math.max(1, Math.min(ceiling, initialLimit));
    }

    public static PregenConcurrencyController forHeap(int ceiling, Runnable onChange) {
        int regionChunks = 32 * 32;
        int latticePassChunks = regionChunks / (PregenTask.CHUNK_LATTICE_STRIDE * PregenTask.CHUNK_LATTICE_STRIDE);
        return new PregenConcurrencyController(ceiling, latticePassChunks, regionChunks, gcTimeShare(HeapSetpoint.hotspot()),
                System::currentTimeMillis, onChange);
    }

    /**
     * The share of wall time the collector aims to stay under: 1 / (1 + GCTimeRatio).
     */
    static double gcTimeShare(HeapSetpoint.VmOptions options) {
        String value = options.value("GCTimeRatio");
        if (value != null) {
            try {
                long ratio = Long.parseLong(value.trim());
                if (ratio > 0L) {
                    return 1D / (1D + ratio);
                }
            } catch (NumberFormatException ignored) {
                return 1D;
            }
        }
        return 1D;
    }

    public void start() {
        HeapHeadroomMonitor.get().addListener(this);
    }

    public void stop() {
        HeapHeadroomMonitor.get().removeListener(this);
        IrisLogging.info("Pregen concurrency: " + cuts.get() + " full-collection cuts, " + increases.get() + " increases, "
                + decreases.get() + " decreases, highest in-flight limit " + Math.max(highestLimit.get(), limit)
                + ", final " + limit + ".");
    }

    public int limit() {
        return limit;
    }

    public boolean admits(int inFlight) {
        if (inFlight < limit) {
            return true;
        }
        saturated.set(true);
        return false;
    }

    public void chunkCompleted() {
        completedChunks.incrementAndGet();
    }

    @Override
    public void onCollection(HeapHeadroomMonitor.Collection collection) {
        int before;
        int after;
        synchronized (this) {
            before = limit;
            long now = clock.getAsLong();
            long completed = completedChunks.get();
            if (collection.full()) {
                if (completed < cutSettlesAt) {
                    return;
                }
                after = Math.max(1, before / 2);
                cutSettlesAt = completed + before;
                slowStart = true;
                recoveryCeiling = before;
                improvedInARow = 0;
                lastRate = Double.NaN;
            } else if (!windowOpen) {
                if (completed >= settlesAt) {
                    windowOpen = true;
                    windowStartMs = now;
                    windowStartChunks = completed;
                    windowPauseMs = 0L;
                    intervalStartMs = now;
                    intervalStartChunks = completed;
                    intervals = 0;
                    intervalRateSum = 0D;
                    intervalRateSquares = 0D;
                }
                return;
            } else {
                windowPauseMs += collection.pauseMillis();
                if (now > intervalStartMs) {
                    double intervalRate = (double) (completed - intervalStartChunks) / (now - intervalStartMs);
                    intervals++;
                    intervalRateSum += intervalRate;
                    intervalRateSquares += intervalRate * intervalRate;
                    intervalStartMs = now;
                    intervalStartChunks = completed;
                }
                long elapsed = now - windowStartMs;
                long chunks = completed - windowStartChunks;
                if (chunks < Math.max(before, windowChunks) || elapsed <= 0L) {
                    return;
                }
                after = nextLimit(before, (double) chunks / elapsed, rateError(), (double) windowPauseMs / elapsed);
            }
            limit = after;
            windowOpen = false;
            settlesAt = completed + Math.max(before, after);
        }
        if (after == before) {
            return;
        }
        onChange.run();
        if (after > before) {
            increases.incrementAndGet();
            highestLimit.accumulateAndGet(after, Math::max);
        } else if (collection.full()) {
            cuts.incrementAndGet();
            logCut(before, after, collection);
        } else {
            decreases.incrementAndGet();
        }
    }

    /**
     * Standard error of the window's mean rate, from the spread of its per-collection interval rates.
     */
    private double rateError() {
        if (intervals < 2) {
            return 0D;
        }
        double mean = intervalRateSum / intervals;
        double variance = Math.max(0D, (intervalRateSquares - intervals * mean * mean) / (intervals - 1));
        return Math.sqrt(variance / intervals);
    }

    private int nextLimit(int before, double rate, double rateError, double pauseShare) {
        boolean collectorStrained = pauseShare > gcTimeShare && pauseShare > lastPauseShare;
        boolean bottleneck = saturated.getAndSet(false);
        double margin = Math.sqrt(rateError * rateError + lastRateError * lastRateError);
        double previousRate = lastRate;
        int trend = Double.isNaN(previousRate) ? 0 : rate - previousRate > margin ? 1 : previousRate - rate > margin ? -1 : 0;
        lastRate = rate;
        lastRateError = rateError;
        lastPauseShare = pauseShare;
        if (!collectorStrained && !bottleneck) {
            return before;
        }
        if (slowStart) {
            if (!collectorStrained && (trend > 0 || Double.isNaN(previousRate)) && before < recoveryCeiling) {
                return (int) Math.min(Math.min(ceiling, recoveryCeiling), (long) before * 2L);
            }
            slowStart = false;
            recoveryCeiling = Integer.MAX_VALUE;
            improvedInARow = 0;
            if (collectorStrained || trend < 0) {
                direction = -1;
                int after = Math.max(1, before / 2);
                step = Math.max(1, after / 2);
                return after;
            }
            direction = 1;
            step = Math.max(1, before / 2);
            return before;
        }
        if (collectorStrained) {
            if (direction > 0) {
                step = Math.max(1, step / 2);
            }
            direction = -1;
            improvedInARow = 0;
        } else if (trend < 0) {
            step = Math.max(1, step / 2);
            direction = -direction;
            improvedInARow = 0;
        } else if (trend > 0) {
            if (++improvedInARow > 1) {
                step = Math.max(1, Math.min(before, step * 2));
            }
        } else {
            improvedInARow = 0;
            return before;
        }
        return (int) Math.max(1L, Math.min(ceiling, (long) before + (long) direction * step));
    }

    private void logCut(int before, int after, HeapHeadroomMonitor.Collection collection) {
        long now = clock.getAsLong();
        long last = lastCutLogAt.get();
        if (last != Long.MIN_VALUE && now - last < CUT_LOG_INTERVAL_MS) {
            return;
        }
        if (!lastCutLogAt.compareAndSet(last, now)) {
            return;
        }
        IrisLogging.info("Pregen full collection: in-flight chunks " + before + " -> " + after
                + " (live " + (collection.liveBytes() >> 20) + " MiB of " + (collection.maxBytes() >> 20) + " MiB).");
    }
}
