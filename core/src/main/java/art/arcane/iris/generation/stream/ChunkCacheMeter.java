package art.arcane.iris.generation.stream;

import art.arcane.iris.generation.cache.HeapBytes;
import art.arcane.iris.generation.memory.CacheMeter;

import java.util.concurrent.atomic.LongAdder;

/**
 * Counts lookups and resolver misses of a VolmLib chunk-column cache, which cannot report its own hits. Hits are the
 * lookups that did not reach the resolver, settled whenever the budget reads the meter.
 */
final class ChunkCacheMeter {
    /**
     * One resident chunk's map entry in VolmLib's linked hash map: the boxed key, its linked node, the weighted
     * value wrapper, the backing hash node and its table slot.
     */
    static final long MAP_ENTRY_BYTES = HeapBytes.BOXED_LONG
            + HeapBytes.object(HeapBytes.references(4))
            + HeapBytes.object(HeapBytes.references(1) + Integer.BYTES)
            + HeapBytes.object(HeapBytes.references(3) + Integer.BYTES)
            + HeapBytes.REFERENCE;
    /**
     * VolmLib derives its access-order refresh interval from the starting size and reaches its longest interval
     * here. The budget sets the real maximum when the cache registers.
     */
    static final int STARTING_CHUNKS = 256;

    private final CacheMeter meter = new CacheMeter();
    private final LongAdder lookups = new LongAdder();
    private long settledLookups;
    private long settledMisses;

    void lookup() {
        lookups.increment();
    }

    void lookups(int count) {
        lookups.add(count);
    }

    void miss(long nanos) {
        meter.miss(nanos);
    }

    void misses(long count, long nanos) {
        meter.misses(count, nanos);
    }

    synchronized CacheMeter settle() {
        long lookupCount = lookups.sum();
        long missCount = meter.misses();
        meter.hits((lookupCount - settledLookups) - (missCount - settledMisses));
        settledLookups = lookupCount;
        settledMisses = missCount;
        return meter;
    }

    static int chunksFor(long bytes, long chunkBytes) {
        return (int) Math.max(1L, Math.min(Integer.MAX_VALUE, Math.max(0L, bytes) / chunkBytes));
    }
}
