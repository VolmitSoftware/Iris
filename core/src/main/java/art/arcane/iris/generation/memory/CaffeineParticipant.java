package art.arcane.iris.generation.memory;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Policy;

import java.util.Objects;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Puts a weighed Caffeine cache under the memory budget by moving its maximum weight to the budget's limit. Build
 * the cache with {@code maximumWeight(Long.MAX_VALUE)} and a weigher that reports retained bytes.
 */
public final class CaffeineParticipant implements MemoryBudget.Participant {
    private final String name;
    private final Supplier<? extends Cache<?, ?>> cache;
    private final CacheMeter meter;
    private final LongSupplier needed;

    public CaffeineParticipant(String name, Supplier<? extends Cache<?, ?>> cache, CacheMeter meter) {
        this(name, cache, meter, () -> 0L);
    }

    /** @param needed the {@link #neededBytes} of the cache */
    public CaffeineParticipant(String name, Supplier<? extends Cache<?, ?>> cache, CacheMeter meter, LongSupplier needed) {
        this.name = Objects.requireNonNull(name, "Cache name");
        this.cache = Objects.requireNonNull(cache, "Cache supplier");
        this.meter = Objects.requireNonNull(meter, "Cache meter");
        this.needed = Objects.requireNonNull(needed, "Needed bytes");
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
    public long weightBytes() {
        Cache<?, ?> current = cache.get();
        if (current == null) {
            return 0L;
        }
        current.cleanUp();
        Policy.Eviction<?, ?> eviction = current.policy().eviction().orElse(null);
        return eviction == null ? 0L : eviction.weightedSize().orElse(0L);
    }

    @Override
    public long neededBytes() {
        return needed.getAsLong();
    }

    @Override
    public void limit(long bytes) {
        Policy.Eviction<?, ?> eviction = eviction();
        if (eviction != null) {
            eviction.setMaximum(Math.max(0L, bytes));
            cache.get().cleanUp();
        }
    }

    private Policy.Eviction<?, ?> eviction() {
        Cache<?, ?> current = cache.get();
        return current == null ? null : current.policy().eviction().orElse(null);
    }
}
