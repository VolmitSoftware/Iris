package art.arcane.iris.generation.memory;

import org.junit.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class MemoryBudgetTest {
    @Test
    public void underBudgetTheFreeRoomIsSplitSoLimitsNeverPassTheBudget() {
        FakeCache a = new FakeCache("a", 100L);
        FakeCache b = new FakeCache("b", 200L);

        long[] limits = MemoryBudget.plan(List.of(
                new MemoryBudget.Sample(a, 100L, 10D),
                new MemoryBudget.Sample(b, 200L, 0D)), 1_000L);

        assertEquals(450L, limits[0]);
        assertEquals(550L, limits[1]);
        assertEquals(1_000L, limits[0] + limits[1]);
    }

    @Test
    public void overBudgetTheLeastWorkSavedPerByteIsCutFirst() {
        FakeCache valuable = new FakeCache("valuable", 400L);
        FakeCache cheap = new FakeCache("cheap", 300L);
        FakeCache idle = new FakeCache("idle", 200L);

        long[] limits = MemoryBudget.plan(List.of(
                new MemoryBudget.Sample(valuable, 400L, 4_000D),
                new MemoryBudget.Sample(cheap, 300L, 30D),
                new MemoryBudget.Sample(idle, 200L, 0D)), 500L);

        assertEquals(400L, limits[0]);
        assertEquals(100L, limits[1]);
        assertEquals(0L, limits[2]);
    }

    @Test
    public void equalValueCutsTheLargerCacheFirst() {
        FakeCache small = new FakeCache("small", 100L);
        FakeCache large = new FakeCache("large", 300L);

        long[] limits = MemoryBudget.plan(List.of(
                new MemoryBudget.Sample(small, 100L, 0D),
                new MemoryBudget.Sample(large, 300L, 0D)), 250L);

        assertEquals(100L, limits[0]);
        assertEquals(150L, limits[1]);
    }

    @Test
    public void rebalanceShrinksRegisteredCachesToTheBudget() {
        AtomicLong headroom = new AtomicLong(-600L);
        MemoryBudget budget = new MemoryBudget(headroom::get);
        FakeCache hot = new FakeCache("hot", 500L);
        FakeCache cold = new FakeCache("cold", 500L);
        budget.register(hot);
        budget.register(cold);
        hot.meter().misses(10L, 10_000L);
        hot.meter().hits(1_000L);

        budget.rebalance();

        assertEquals(400L, budget.budgetBytes());
        assertEquals(400L, hot.weight + cold.weight);
        assertEquals(400L, hot.weight);
        assertEquals(0L, cold.weight);
        assertEquals(400L, budget.retainedBytes());
    }

    @Test
    public void hitsAreCountedPerWindowSoStaleHistoryStopsProtectingACache() {
        AtomicLong headroom = new AtomicLong(0L);
        MemoryBudget budget = new MemoryBudget(headroom::get);
        FakeCache once = new FakeCache("once", 500L);
        FakeCache steady = new FakeCache("steady", 500L);
        budget.register(once);
        budget.register(steady);
        once.meter().misses(1L, 1_000L);
        once.meter().hits(1_000L);
        steady.meter().misses(1L, 1_000L);
        budget.rebalance();

        steady.meter().hits(10L);
        headroom.set(-500L);
        budget.rebalance();

        assertEquals(0L, once.weight);
        assertEquals(500L, steady.weight);
    }

    @Test
    public void unregisteredCachesAreNoLongerLimited() {
        AtomicLong headroom = new AtomicLong(-1_000L);
        MemoryBudget budget = new MemoryBudget(headroom::get);
        FakeCache cache = new FakeCache("gone", 500L);
        budget.register(cache);
        budget.unregister(cache);

        budget.rebalance();

        assertEquals(500L, cache.weight);
        assertTrue(budget.participants().isEmpty());
    }

    @Test
    public void onlyACacheThatWasCutIsWeighedAgain() {
        AtomicLong headroom = new AtomicLong(1_000L);
        MemoryBudget budget = new MemoryBudget(headroom::get);
        FakeCache kept = new FakeCache("kept", 300L);
        FakeCache cut = new FakeCache("cut", 500L);
        budget.register(kept);
        budget.register(cut);
        kept.meter().misses(1L, 1_000L);
        kept.meter().hits(1_000L);
        kept.weighings = 0;
        cut.weighings = 0;

        headroom.set(-200L);
        budget.rebalance();

        assertEquals(1, kept.weighings);
        assertEquals(2, cut.weighings);
        assertEquals(600L, budget.retainedBytes());
    }

    static final class FakeCache implements MemoryBudget.Participant {
        private final String name;
        private final CacheMeter meter = new CacheMeter();
        private long weight;
        private int weighings;

        FakeCache(String name, long weight) {
            this.name = name;
            this.weight = weight;
        }

        @Override
        public String name() {
            return name;
        }

        @Override
        public long weightBytes() {
            weighings++;
            return weight;
        }

        @Override
        public CacheMeter meter() {
            return meter;
        }

        @Override
        public void limit(long bytes) {
            weight = Math.min(weight, bytes);
        }
    }
}
