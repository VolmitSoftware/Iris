package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.cache.Cache;
import art.arcane.iris.generation.cache.ConcurrentClockCache;
import art.arcane.iris.generation.memory.CacheMeter;
import art.arcane.iris.generation.memory.ClockCacheParticipant;
import art.arcane.iris.generation.memory.MemoryBudget;
import art.arcane.iris.generation.runtime.IrisComplex;

/** Remembers which chunks have floating islands: every chunk in reach asks, and each answer takes 256 biomes. */
final class IslandChunks implements MemoryBudget.Participant {
    private static final long MAXIMUM_BYTES = 1L << 18;

    private final ConcurrentClockCache<Boolean> answers = new ConcurrentClockCache<>(ConcurrentClockCache.WAYS);
    private final CacheMeter meter = new CacheMeter();
    private final ClockCacheParticipant<Boolean> participant =
            new ClockCacheParticipant<>("Floating island chunks", answers, answer -> 0L, 1L, meter);

    IslandChunks(MemoryBudget budget) {
        budget.register(this);
    }

    boolean has(IrisComplex complex, int chunkX, int chunkZ) {
        long key = Cache.key(chunkX, chunkZ);
        Boolean known = answers.get(key);
        if (known != null) {
            meter.hit();
            return known;
        }
        long started = System.nanoTime();
        boolean islands = MantleFloatingObjectComponent.hasIslands(complex, chunkX, chunkZ);
        meter.miss(System.nanoTime() - started);
        return answers.putIfAbsent(key, islands);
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

    @Override
    public void limit(long bytes) {
        participant.limit(Math.min(bytes, MAXIMUM_BYTES));
    }
}
