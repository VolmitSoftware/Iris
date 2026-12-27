package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.cache.Cache;
import art.arcane.iris.generation.cache.ConcurrentClockCache;
import art.arcane.iris.generation.cache.HeapBytes;
import art.arcane.iris.generation.memory.CacheMeter;
import art.arcane.iris.generation.memory.ClockCacheParticipant;
import art.arcane.iris.generation.memory.MemoryBudget;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.stream.ProvisionalSampling;

import java.util.concurrent.atomic.AtomicLongArray;

/** Remembers which chunks have floating islands, two bits for each: every chunk in reach asks. */
final class IslandChunks implements MemoryBudget.Participant {
    private static final int TILE_SHIFT = 5;
    private static final int TILE_CHUNKS = 1 << TILE_SHIFT;
    private static final int TILE_MASK = TILE_CHUNKS - 1;
    private static final long TILE_BYTES = HeapBytes.object(HeapBytes.REFERENCE) + HeapBytes.longs(TILE_CHUNKS);
    private static final long MAXIMUM_BYTES = 1L << 18;

    /** One long for each row of chunks along x: the low half says which are known, the high half which have islands. */
    private final ConcurrentClockCache<AtomicLongArray> tiles = new ConcurrentClockCache<>(ConcurrentClockCache.WAYS);
    private final CacheMeter meter = new CacheMeter();
    private final ClockCacheParticipant<AtomicLongArray> participant =
            new ClockCacheParticipant<>("Floating island chunks", tiles, (AtomicLongArray tile) -> TILE_BYTES, TILE_BYTES, meter);

    IslandChunks(MemoryBudget budget) {
        budget.register(this);
    }

    boolean has(IrisComplex complex, int chunkX, int chunkZ) {
        long key = Cache.key(chunkX >> TILE_SHIFT, chunkZ >> TILE_SHIFT);
        int row = chunkZ & TILE_MASK;
        long known = 1L << (chunkX & TILE_MASK);
        long islands = known << TILE_CHUNKS;
        AtomicLongArray tile = tiles.get(key);
        long answers = tile == null ? 0L : tile.getAcquire(row);
        if ((answers & known) != 0L) {
            meter.hit();
            return (answers & islands) != 0L;
        }
        long started = System.nanoTime();
        long revision = ProvisionalSampling.revision();
        boolean found = complex.hasFloatingIslands(chunkX, chunkZ);
        meter.miss(System.nanoTime() - started);
        if (revision == ProvisionalSampling.revision()) {
            AtomicLongArray kept = tile == null ? tiles.putIfAbsent(key, new AtomicLongArray(TILE_CHUNKS)) : tile;
            kept.getAndAccumulate(row, found ? known | islands : known, (long left, long right) -> left | right);
        }
        return found;
    }

    void clear() {
        tiles.clear();
    }

    @Override
    public String name() {
        return participant.name();
    }

    @Override
    public CacheMeter meter() {
        return meter;
    }

    @Override
    public long weightBytes() {
        return participant.weightBytes();
    }

    /** So few bytes that dropping them only makes every chunk in reach work its answer out again. */
    @Override
    public long neededBytes() {
        return MAXIMUM_BYTES;
    }

    @Override
    public void limit(long bytes) {
        participant.limit(Math.min(bytes, MAXIMUM_BYTES));
    }
}
