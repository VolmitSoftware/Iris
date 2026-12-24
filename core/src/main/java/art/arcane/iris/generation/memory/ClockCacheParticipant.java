package art.arcane.iris.generation.memory;

import art.arcane.iris.generation.cache.ConcurrentClockCache;

import java.util.Objects;
import java.util.function.ToLongFunction;

/**
 * Puts a {@link ConcurrentClockCache} under the memory budget. The capacity follows the byte limit using the
 * measured average entry weight; it grows only while the cache is evicting live entries, and shrinks as soon as
 * the retained weight passes the limit.
 */
public final class ClockCacheParticipant<V> implements MemoryBudget.Participant {
    private static final long SLOT_BYTES = Long.BYTES;
    private static final long ENTRY_BYTES = 4L * Long.BYTES;

    private final String name;
    private final ConcurrentClockCache<V> cache;
    private final ToLongFunction<? super V> weigher;
    private final long nominalEntryBytes;
    private final CacheMeter meter;
    private long lastEvictions = -1L;
    private Tally weighed;

    public ClockCacheParticipant(String name, ConcurrentClockCache<V> cache, ToLongFunction<? super V> weigher,
                                 long nominalEntryBytes, CacheMeter meter) {
        this.name = Objects.requireNonNull(name, "Cache name");
        this.cache = Objects.requireNonNull(cache, "Clock cache");
        this.weigher = Objects.requireNonNull(weigher, "Entry weigher");
        this.nominalEntryBytes = Math.max(1L, nominalEntryBytes);
        this.meter = Objects.requireNonNull(meter, "Cache meter");
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public CacheMeter meter() {
        return meter;
    }

    @Override
    public synchronized long weightBytes() {
        weighed = weigh();
        return weighed.weightBytes();
    }

    /**
     * Uses the weights {@link #weightBytes} counted for this limit, once.
     */
    @Override
    public synchronized void limit(long bytes) {
        Tally tally = weighed == null ? weigh() : weighed;
        weighed = null;
        double perEntry = tally.entries() > 0L
                ? (double) tally.values() / (double) tally.entries() + ENTRY_BYTES + SLOT_BYTES
                : nominalEntryBytes + ENTRY_BYTES + SLOT_BYTES;
        int target = (int) Math.max(ConcurrentClockCache.WAYS, Math.min(Integer.MAX_VALUE >> 1, Math.floor(Math.max(0L, bytes) / perEntry)));
        long weight = tally.weightBytes();
        long evictions = cache.evictions();
        boolean contended = lastEvictions < 0L || evictions != lastEvictions;
        lastEvictions = evictions;
        int capacity = cache.capacity();
        if (weight > bytes && target < capacity) {
            cache.resize(target);
        } else if (contended && target > capacity) {
            cache.resize(target);
        }
    }

    private Tally weigh() {
        long[] entries = new long[1];
        long values = cache.weigh((V value) -> {
            entries[0]++;
            return weigher.applyAsLong(value);
        });
        return new Tally(entries[0], values, (long) cache.capacity() / ConcurrentClockCache.WAYS * SLOT_BYTES);
    }

    private record Tally(long entries, long values, long tableBytes) {
        private long weightBytes() {
            return values + entries * ENTRY_BYTES + tableBytes;
        }
    }
}
