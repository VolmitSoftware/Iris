package art.arcane.iris.generation.cache;

import art.arcane.iris.generation.memory.CacheMeter;
import art.arcane.iris.generation.memory.ChunksInFlight;
import art.arcane.iris.generation.memory.MemoryBudget;

import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.Comparator;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

/**
 * One budget participant over many owners that each retain a single rebuildable value. Slots are held weakly, so a
 * slot that is no longer reachable leaves the budget with its value. Under a limit the least recently used values
 * are released first.
 */
public final class WeakLruParticipant implements MemoryBudget.Participant {
    public abstract static class Slot {
        private volatile long lastUse;
        private Tracked tracked;

        /**
         * Drops the retained value so the owner rebuilds it on next use. Called under the participant lock, so it must
         * not take the owner's locks.
         */
        protected abstract void release();
    }

    private static final class Tracked extends WeakReference<Slot> {
        private static final long BYTES = HeapBytes.object(4L * HeapBytes.REFERENCE + 2L * Long.BYTES)
                + 2L * HeapBytes.REFERENCE;

        private long weight;
        private long stamp;

        private Tracked(Slot slot, ReferenceQueue<Slot> queue) {
            super(slot, queue);
            stamp = slot.lastUse;
        }
    }

    private final String name;
    private final Supplier<MemoryBudget> budget;
    private final AtomicBoolean registered = new AtomicBoolean();
    private final CacheMeter meter = new CacheMeter();
    private final ReferenceQueue<Slot> collected = new ReferenceQueue<>();
    // A hit updates only the slot, so the stamps here are lower bounds. fit() refreshes the
    // oldest one before it evicts.
    private final PriorityQueue<Tracked> tracked = new PriorityQueue<>(Comparator.comparingLong(entry -> entry.stamp));
    private int retired;
    private long sampledBytes;
    private int samples;

    // Keeps one very large structure from reserving the heap.
    private static final long ACTIVE_MAX = Runtime.getRuntime().maxMemory() / 512L;

    @Override
    public synchronized long neededBytes() {
        return Math.min(ACTIVE_MAX, ChunksInFlight.bytes(sampledBytes, samples));
    }

    private long weight;
    private long limit = Long.MAX_VALUE;

    public WeakLruParticipant(String name, Supplier<MemoryBudget> budget) {
        this.name = Objects.requireNonNull(name, "Participant name");
        this.budget = Objects.requireNonNull(budget, "Memory budget");
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public CacheMeter meter() {
        return meter;
    }

    public void hit(Slot slot) {
        slot.lastUse = System.nanoTime();
        meter.hit();
    }

    /**
     * Records a rebuilt value. {@code publish} stores it in the slot under the participant lock, so a concurrent
     * release cannot leave the weight counted for a value that is gone.
     */
    public void retain(Slot slot, Runnable publish, long bytes, long rebuildNanos) {
        if (registered.compareAndSet(false, true)) {
            budget.get().register(this);
        }
        // After registering, which samples the counters, so the first miss counts.
        meter.miss(rebuildNanos);
        synchronized (this) {
            expunge();
            slot.lastUse = System.nanoTime();
            publish.run();
            Tracked entry = slot.tracked;
            long valueBytes = Math.max(0L, bytes);
            if (samples >= 4096) {
                samples /= 2;
                sampledBytes /= 2;
            }
            samples++;
            sampledBytes += Math.min(valueBytes, ACTIVE_MAX) + Tracked.BYTES;
            if (valueBytes > limit - Tracked.BYTES) {
                // It would push out every other value and still not fit.
                if (entry != null) {
                    retire(entry);
                    slot.tracked = null;
                }
                slot.release();
                return;
            }
            if (entry == null) {
                entry = new Tracked(slot, collected);
                slot.tracked = entry;
                tracked.add(entry);
            }
            long entryBytes = valueBytes + Tracked.BYTES;
            weight += entryBytes - entry.weight;
            entry.weight = entryBytes;
            fit();
        }
    }

    @Override
    public synchronized long weightBytes() {
        expunge();
        return weight;
    }

    @Override
    public synchronized void limit(long bytes) {
        expunge();
        limit = Math.max(0L, bytes);
        fit();
    }

    private void fit() {
        if (weight <= limit) {
            return;
        }
        // Later hits count as now, or a busy slot could postpone the eviction forever.
        long now = System.nanoTime();
        while (weight > limit) {
            Tracked entry = tracked.remove();
            if (entry.weight == 0L) {
                retired--;
                continue;
            }
            Slot slot = entry.get();
            if (slot != null) {
                long stamp = Math.min(now, slot.lastUse);
                if (stamp > entry.stamp) {
                    entry.stamp = stamp;
                    tracked.add(entry);
                    continue;
                }
                slot.release();
                slot.tracked = null;
            }
            weight -= entry.weight;
            entry.weight = 0L;
        }
    }

    private void expunge() {
        Tracked entry;
        while ((entry = (Tracked) collected.poll()) != null) {
            retire(entry);
        }
        // Removing one entry from a PriorityQueue scans all of it, so collected ones go in bulk.
        if (retired > 32 && retired > tracked.size() / 2) {
            tracked.removeIf(value -> value.weight == 0L);
            retired = 0;
        }
    }

    private void retire(Tracked entry) {
        if (entry.weight != 0L) {
            weight -= entry.weight;
            entry.weight = 0L;
            retired++;
        }
    }
}
