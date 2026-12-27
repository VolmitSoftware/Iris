package art.arcane.iris.generation.memory;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.junit.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;

public class CaffeineParticipantTest {
    private final CacheMeter meter = new CacheMeter();
    private final Cache<Integer, String> cache = Caffeine.newBuilder().maximumWeight(Long.MAX_VALUE)
            .weigher((Integer key, String value) -> 100).build();

    @Test
    public void onAFullHeapACacheInUseKeepsWhatItsOwnerNeeds() {
        assertEquals(3L, keptOnAFullHeap(new CaffeineParticipant("test", () -> cache, meter, () -> 300L)));
    }

    @Test
    public void onAFullHeapACacheThatNeedsNothingIsEmptied() {
        assertEquals(0L, keptOnAFullHeap(new CaffeineParticipant("test", () -> cache, meter)));
    }

    @Test
    public void whatIsNeededMayGrowWhileTheCacheIsEmpty() {
        AtomicLong needed = new AtomicLong();
        CaffeineParticipant participant = new CaffeineParticipant("test", () -> cache, meter, needed::get);
        assertEquals(0L, keptOnAFullHeap(participant));

        needed.set(200L);
        assertEquals(2L, keptOnAFullHeap(participant));
    }

    private long keptOnAFullHeap(CaffeineParticipant participant) {
        MemoryBudget budget = new MemoryBudget(() -> -10_000L);
        budget.register(participant);
        meter.miss(1L);
        budget.rebalance();
        for (int key = 0; key < 10; key++) {
            cache.put(key, "value");
        }
        cache.cleanUp();
        return cache.estimatedSize();
    }
}
