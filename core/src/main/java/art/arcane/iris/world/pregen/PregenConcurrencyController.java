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
 * the second faster window in a row and halves it on each reversal. One step back takes at most half the limit, because
 * a window under a tiny limit takes too long to correct it. A raise that measurably lifts the collector's pause time over
 * its own target steps back the same way, but not below the worker threads: fewer chunks than that leave cores idle and
 * only save collector time by generating less. Pause time that rises under an unchanged limit has another cause.
 *
 * <p>A full collection that ran out of heap halves the limit once until the chunks admitted before it have completed. From
 * then on every collection that leaves the live set under the setpoint doubles the limit again, up to where it was cut,
 * without waiting for a window: garbage from starting the server and caches that had to shrink cause such collections
 * too. When another one comes before the pause of the last is back within the collector's target share, the limit stays
 * down until it is, so even a limit the heap cannot hold costs little more pause time than that share.
 */
public final class PregenConcurrencyController implements HeapHeadroomMonitor.Listener {
    private static final long CUT_LOG_INTERVAL_MS = TimeUnit.SECONDS.toMillis(30L);

    private final int ceiling;
    private final int windowChunks;
    private final int workerThreads;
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
    private long pausePaidOffAtMs = Long.MIN_VALUE;
    private long recoversAtMs;
    private int recoversTo;
    private boolean recoversSlowStart;
    private boolean slowStart = true;
    private int recoveryCeiling = Integer.MAX_VALUE;
    private int step = 1;
    private int direction = 1;
    private int improvedInARow;
    private boolean raised;
    private double lastRate = Double.NaN;
    private double lastRateError;
    private double lastPauseShare;
    private double lastPauseShareError;
    private boolean windowOpen;
    private long settlesAt;
    private long windowStartMs;
    private long windowStartChunks;
    private long windowPauseMs;
    private long intervalStartMs;
    private long intervalStartChunks;
    private final Spread intervalRates = new Spread();
    private final Spread intervalPauseShares = new Spread();

    public PregenConcurrencyController(int ceiling, int initialLimit, int windowChunks, int workerThreads, double gcTimeShare,
                                       LongSupplier clock, Runnable onChange) {
        if (ceiling < 1) {
            throw new IllegalArgumentException("Pregen concurrency ceiling must be positive");
        }
        if (!(gcTimeShare > 0D)) {
            throw new IllegalArgumentException("Collector time share must be positive: " + gcTimeShare);
        }
        this.ceiling = ceiling;
        this.windowChunks = Math.max(1, windowChunks);
        this.workerThreads = Math.max(1, workerThreads);
        this.gcTimeShare = gcTimeShare;
        this.clock = Objects.requireNonNull(clock, "Clock");
        this.onChange = Objects.requireNonNull(onChange, "Change callback");
        this.limit = Math.max(1, Math.min(ceiling, initialLimit));
    }

    public static PregenConcurrencyController forHeap(int ceiling, Runnable onChange) {
        int regionChunks = 32 * 32;
        int latticePassChunks = regionChunks / (PregenTask.CHUNK_LATTICE_STRIDE * PregenTask.CHUNK_LATTICE_STRIDE);
        Runtime runtime = Runtime.getRuntime();
        int processors = runtime.availableProcessors();
        int initial = latticePassChunks * initialPasses(processors, runtime.maxMemory());
        return new PregenConcurrencyController(ceiling, initial, regionChunks, processors,
                gcTimeShare(HeapSetpoint.hotspot()), System::currentTimeMillis, onChange);
    }

    // A large server can ask for more chunks while the first structure sites are still being resolved.
    static int initialPasses(int processors, long heapBytes) {
        return (int) Math.clamp(Math.min(processors / 8, heapBytes / (6L << 30)), 1L, 4L);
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
            boolean recovered = false;
            if (collection.heapExhausted()) {
                boolean repeated = now < pausePaidOffAtMs;
                pausePaidOffAtMs = now + (long) Math.ceil(collection.pauseMillis() / gcTimeShare);
                recoversAtMs = repeated ? pausePaidOffAtMs : now;
                if (completed < cutSettlesAt) {
                    return;
                }
                after = Math.max(1, before / 2);
                if (before >= recoversTo) {
                    recoversTo = before;
                    recoversSlowStart = slowStart;
                }
                cutSettlesAt = completed + before;
                slowStart = true;
                recoveryCeiling = before;
                improvedInARow = 0;
                lastRate = Double.NaN;
            } else if (collection.full()) {
                return;
            } else if (before < recoversTo && completed >= cutSettlesAt && now >= recoversAtMs
                    && collection.cycleLiveBytes() <= collection.setpointBytes()) {
                recovered = true;
                after = (int) Math.min(recoversTo, (long) before * 2L);
                if (after == recoversTo) {
                    recoversTo = 0;
                    slowStart = recoversSlowStart;
                    recoveryCeiling = Integer.MAX_VALUE;
                    improvedInARow = 0;
                }
                lastRate = Double.NaN;
            } else if (!windowOpen) {
                if (completed >= settlesAt) {
                    windowOpen = true;
                    windowStartMs = now;
                    windowStartChunks = completed;
                    windowPauseMs = 0L;
                    intervalStartMs = now;
                    intervalStartChunks = completed;
                    intervalRates.clear();
                    intervalPauseShares.clear();
                }
                return;
            } else {
                windowPauseMs += collection.pauseMillis();
                if (now > intervalStartMs) {
                    double intervalMs = now - intervalStartMs;
                    intervalRates.add((completed - intervalStartChunks) / intervalMs);
                    intervalPauseShares.add(collection.pauseMillis() / intervalMs);
                    intervalStartMs = now;
                    intervalStartChunks = completed;
                }
                long elapsed = now - windowStartMs;
                long chunks = completed - windowStartChunks;
                if (chunks < Math.max(before, windowChunks) || elapsed <= 0L) {
                    return;
                }
                after = nextLimit(before, (double) chunks / elapsed, intervalRates.standardError(),
                        (double) windowPauseMs / elapsed, intervalPauseShares.standardError());
                if (after < before || after >= recoversTo) {
                    recoversTo = 0;
                }
            }
            // A recovered limit was measured before its cut, so more pause time under it is not the raise's doing.
            raised = after > before && !recovered;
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
        } else if (collection.heapExhausted()) {
            cuts.incrementAndGet();
            logCut(before, after, collection);
        } else {
            decreases.incrementAndGet();
        }
    }

    private int nextLimit(int before, double rate, double rateError, double pauseShare, double pauseShareError) {
        boolean collectorStrained = raised && before > workerThreads && pauseShare > gcTimeShare
                && pauseShare - lastPauseShare > combined(pauseShareError, lastPauseShareError);
        boolean bottleneck = saturated.getAndSet(false);
        double margin = combined(rateError, lastRateError);
        double previousRate = lastRate;
        int trend = Double.isNaN(previousRate) ? 0 : rate - previousRate > margin ? 1 : previousRate - rate > margin ? -1 : 0;
        lastRate = rate;
        lastRateError = rateError;
        lastPauseShare = pauseShare;
        lastPauseShareError = pauseShareError;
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
                int after = Math.max(collectorStrained ? workerThreads : 1, before / 2);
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
        if (direction > 0) {
            return (int) Math.min(ceiling, (long) before + step);
        }
        return Math.max(collectorStrained ? workerThreads : 1, before - Math.min(step, before / 2));
    }

    private static double combined(double firstError, double secondError) {
        return Math.sqrt(firstError * firstError + secondError * secondError);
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
                + " (" + collection.cause() + ", live " + (collection.liveBytes() >> 20) + " MiB of " + (collection.maxBytes() >> 20)
                + " MiB).");
    }

    private static final class Spread {
        private int count;
        private double sum;
        private double squares;

        private void add(double value) {
            count++;
            sum += value;
            squares += value * value;
        }

        private void clear() {
            count = 0;
            sum = 0D;
            squares = 0D;
        }

        private double standardError() {
            if (count < 2) {
                return 0D;
            }
            double mean = sum / count;
            double variance = Math.max(0D, (squares - count * mean * mean) / (count - 1));
            return Math.sqrt(variance / count);
        }
    }
}
