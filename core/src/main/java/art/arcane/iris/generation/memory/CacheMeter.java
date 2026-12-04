package art.arcane.iris.generation.memory;

import java.util.concurrent.atomic.LongAdder;

/**
 * Hit, miss and rebuild time counters a budgeted cache reports to the memory budget.
 */
public final class CacheMeter {
    private final LongAdder hits = new LongAdder();
    private final LongAdder misses = new LongAdder();
    private final LongAdder rebuildNanos = new LongAdder();

    public void hit() {
        hits.increment();
    }

    public void hits(long count) {
        if (count > 0L) {
            hits.add(count);
        }
    }

    public void miss(long nanos) {
        misses.increment();
        rebuildNanos.add(Math.max(0L, nanos));
    }

    public void misses(long count, long nanos) {
        if (count > 0L) {
            misses.add(count);
            rebuildNanos.add(Math.max(0L, nanos));
        }
    }

    public long hits() {
        return hits.sum();
    }

    public long misses() {
        return misses.sum();
    }

    public long rebuildNanos() {
        return rebuildNanos.sum();
    }

    public double rebuildNanosPerMiss() {
        long missed = misses();
        return missed <= 0L ? 0D : (double) rebuildNanos() / (double) missed;
    }
}
