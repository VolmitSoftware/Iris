package art.arcane.iris.generation.land;

import art.arcane.iris.generation.memory.CacheMeter;
import art.arcane.iris.generation.memory.CaffeineParticipant;
import art.arcane.iris.generation.memory.MemoryBudget;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.function.ToIntFunction;

/** Remembers what is made for a square, under the memory budget. What the last callers used comes back without a lock. */
final class LandCache<T> implements MemoryBudget.Participant, AutoCloseable {
    private static final int RECENT = 256;
    private static final int ENTRY_BYTES = 96;

    private final Maker<T> maker;
    private final MemoryBudget budget;
    private final CacheMeter meter = new CacheMeter();
    private final Cache<Long, T> squares;
    private final CaffeineParticipant retained;
    private volatile AtomicReferenceArray<Recent<T>> recent = new AtomicReferenceArray<>(RECENT);

    /** @param bytes about how much memory a square takes */
    LandCache(String name, MemoryBudget budget, ToIntFunction<T> bytes, Maker<T> maker) {
        this.maker = maker;
        this.budget = budget;
        squares = Caffeine.newBuilder().maximumWeight(Long.MAX_VALUE)
                .weigher((Long key, T square) -> ENTRY_BYTES + bytes.applyAsInt(square)).build();
        retained = new CaffeineParticipant(name, () -> squares, meter);
        budget.register(this);
    }

    T get(int squareX, int squareZ) {
        long key = (long) squareX << 32 | squareZ & 0xFFFFFFFFL;
        AtomicReferenceArray<Recent<T>> recent = this.recent;
        int slot = squareX * 31 + squareZ & RECENT - 1;
        Recent<T> last = recent.getAcquire(slot);
        if (last != null && last.key == key) {
            meter.hit();
            return last.square;
        }
        T square = squares.getIfPresent(key);
        if (square == null) {
            square = squares.get(key, missing -> make(squareX, squareZ));
        } else {
            meter.hit();
        }
        recent.setRelease(slot, new Recent<>(key, square));
        return square;
    }

    /** Whether a square comes back without being made. */
    boolean has(int squareX, int squareZ) {
        return squares.getIfPresent((long) squareX << 32 | squareZ & 0xFFFFFFFFL) != null;
    }

    private T make(int squareX, int squareZ) {
        long start = System.nanoTime();
        T made = maker.make(squareX, squareZ);
        meter.miss(System.nanoTime() - start);
        return made;
    }

    void clear() {
        squares.invalidateAll();
        recent = new AtomicReferenceArray<>(RECENT);
    }

    @Override
    public String name() {
        return retained.name();
    }

    @Override
    public CacheMeter meter() {
        return meter;
    }

    @Override
    public long weightBytes() {
        return retained.weightBytes();
    }

    /** What callers used last goes too. It would stay without weight, and hide from the cache which squares are in use. */
    @Override
    public void limit(long bytes) {
        retained.limit(bytes);
        recent = new AtomicReferenceArray<>(RECENT);
    }

    @Override
    public void close() {
        budget.unregister(this);
        clear();
    }

    @FunctionalInterface
    interface Maker<T> {
        T make(int squareX, int squareZ);
    }

    private record Recent<T>(long key, T square) {
    }
}
