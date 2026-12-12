package art.arcane.iris.generation.cache;

import art.arcane.iris.generation.memory.CacheMeter;
import art.arcane.iris.generation.memory.MemoryBudget;

import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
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
        private static final long BYTES = HeapBytes.object(4L * HeapBytes.REFERENCE + Long.BYTES)
                + HeapBytes.object(3L * HeapBytes.REFERENCE + Integer.BYTES) + HeapBytes.REFERENCE;

        private long weight;

        private Tracked(Slot slot, ReferenceQueue<Slot> queue) {
            super(slot, queue);
        }
    }

    private final String name;
    private final Supplier<MemoryBudget> budget;
    private final AtomicBoolean registered = new AtomicBoolean();
    private final CacheMeter meter = new CacheMeter();
    private final ReferenceQueue<Slot> collected = new ReferenceQueue<>();
    private final Set<Tracked> tracked = new HashSet<>();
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
        meter.miss(rebuildNanos);
        if (registered.compareAndSet(false, true)) {
            budget.get().register(this);
        }
        synchronized (this) {
            expunge();
            slot.lastUse = System.nanoTime();
            publish.run();
            Tracked entry = slot.tracked;
            if (entry == null) {
                entry = new Tracked(slot, collected);
                slot.tracked = entry;
                tracked.add(entry);
            }
            long entryBytes = Math.max(0L, bytes) + Tracked.BYTES;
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
        List<Candidate> candidates = new ArrayList<>(tracked.size());
        for (Tracked entry : tracked) {
            Slot slot = entry.get();
            if (slot != null) {
                candidates.add(new Candidate(entry, slot, slot.lastUse));
            }
        }
        candidates.sort(Comparator.comparingLong(Candidate::stamp));
        for (Candidate candidate : candidates) {
            if (weight <= limit) {
                return;
            }
            candidate.slot().release();
            candidate.slot().tracked = null;
            forget(candidate.entry());
        }
    }

    private record Candidate(Tracked entry, Slot slot, long stamp) {
    }

    private void expunge() {
        Tracked entry;
        while ((entry = (Tracked) collected.poll()) != null) {
            forget(entry);
        }
    }

    private void forget(Tracked entry) {
        if (tracked.remove(entry)) {
            weight -= entry.weight;
        }
        entry.weight = 0L;
    }
}
