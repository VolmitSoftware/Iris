package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.cache.Cache;
import art.arcane.iris.generation.cache.ConcurrentClockCache;
import art.arcane.iris.generation.memory.CacheMeter;
import art.arcane.iris.generation.memory.ClockCacheParticipant;
import art.arcane.iris.generation.memory.MemoryBudget;
import art.arcane.iris.generation.stream.ProvisionalSampling;

/** Remembers how far the objects of each chunk reach: every chunk within the farthest reach asks. */
final class SourceReaches implements MemoryBudget.Participant {
    private static final long MAXIMUM_BYTES = 1L << 18;

    private final ConcurrentClockCache<Integer> answers = new ConcurrentClockCache<>(ConcurrentClockCache.WAYS);
    private final CacheMeter meter = new CacheMeter();
    private final ClockCacheParticipant<Integer> participant =
            new ClockCacheParticipant<>("Object source reaches", answers, answer -> 0L, 1L, meter);

    SourceReaches(MemoryBudget budget) {
        budget.register(this);
    }

    int at(int chunkX, int chunkZ, SourceReach reach) {
        long key = Cache.key(chunkX, chunkZ);
        Integer known = answers.get(key);
        if (known != null) {
            meter.hit();
            return known;
        }
        long started = System.nanoTime();
        long revision = ProvisionalSampling.revision();
        int found = reach.at(chunkX, chunkZ);
        meter.miss(System.nanoTime() - started);
        if (revision == ProvisionalSampling.revision()) {
            answers.putIfAbsent(key, found);
        }
        return found;
    }

    void clear() {
        answers.clear();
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

    @FunctionalInterface
    interface SourceReach {
        /** How far the objects reach that are placed from the chunk, in blocks from the column they stand on. */
        int at(int chunkX, int chunkZ);
    }
}
