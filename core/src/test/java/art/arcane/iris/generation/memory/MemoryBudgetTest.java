package art.arcane.iris.generation.memory;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class MemoryBudgetTest {
    @Test
    public void underBudgetTheFreeRoomIsSplitSoLimitsNeverPassTheBudget() {
        FakeCache a = new FakeCache("a", 100L);
        FakeCache b = new FakeCache("b", 200L);

        long[] limits = MemoryBudget.plan(List.of(
                new MemoryBudget.Sample(a, 100L, 0L, 10D),
                new MemoryBudget.Sample(b, 200L, 0L, 0D)), 1_000L);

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
                new MemoryBudget.Sample(valuable, 400L, 0L, 4_000D),
                new MemoryBudget.Sample(cheap, 300L, 0L, 30D),
                new MemoryBudget.Sample(idle, 200L, 0L, 0D)), 500L);

        assertEquals(400L, limits[0]);
        assertEquals(100L, limits[1]);
        assertEquals(0L, limits[2]);
    }

    @Test
    public void equalValueCutsTheLargerCacheFirst() {
        FakeCache small = new FakeCache("small", 100L);
        FakeCache large = new FakeCache("large", 300L);

        long[] limits = MemoryBudget.plan(List.of(
                new MemoryBudget.Sample(small, 100L, 0L, 0D),
                new MemoryBudget.Sample(large, 300L, 0L, 0D)), 250L);

        assertEquals(100L, limits[0]);
        assertEquals(150L, limits[1]);
    }

    @Test
    public void overBudgetIdleBytesOfEveryCacheGoBeforeBytesInUse() {
        FakeCache plates = new FakeCache("plates", 600L);
        FakeCache cheap = new FakeCache("cheap", 300L);

        List<MemoryBudget.Sample> samples = List.of(
                new MemoryBudget.Sample(plates, 600L, 400L, Double.POSITIVE_INFINITY),
                new MemoryBudget.Sample(cheap, 300L, 100L, 1D));

        assertArrayEquals(new long[]{550L, 200L}, MemoryBudget.plan(samples, 750L));
        assertArrayEquals(new long[]{200L, 150L}, MemoryBudget.plan(samples, 350L));
        assertArrayEquals(new long[]{100L, 0L}, MemoryBudget.plan(samples, 100L));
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
    public void hitsOlderThanTheLastTwoWindowsStopProtectingACache() {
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
        budget.startWindow();
        budget.startWindow();

        steady.meter().hits(10L);
        headroom.set(-500L);
        budget.rebalance();

        assertEquals(0L, once.weight);
        assertEquals(500L, steady.weight);
    }

    @Test
    public void aCacheWithoutHitsSinceTheLastCollectionKeepsItsValue() {
        AtomicLong headroom = new AtomicLong(0L);
        MemoryBudget budget = new MemoryBudget(headroom::get);
        FakeCache valuable = new FakeCache("valuable", 100L);
        FakeCache cheap = new FakeCache("cheap", 500L);
        budget.register(valuable);
        budget.register(cheap);
        valuable.meter().misses(1L, 1_000_000L);
        valuable.meter().hits(1_000L);
        cheap.meter().misses(1L, 10L);
        cheap.meter().hits(1_000L);
        budget.rebalance();
        budget.startWindow();

        cheap.meter().hits(1L);
        headroom.set(-300L);
        budget.forgetRoom();
        budget.rebalance();

        assertEquals(100L, valuable.weight);
        assertEquals(200L, cheap.weight);
    }

    @Test
    public void garbageLeftByACutDoesNotCutAgain() {
        AtomicLong headroom = new AtomicLong(100L);
        MemoryBudget budget = new MemoryBudget(headroom::get);
        FakeCache cache = new FakeCache("cache", 1_000L);
        budget.register(cache);
        budget.rebalance();
        budget.startWindow();
        cache.weight = 1_300L;
        headroom.set(-200L);
        budget.rebalance();
        assertEquals(1_100L, cache.weight);

        // The 200 bytes just dropped still sit in the old generation, next to 100 more that were promoted.
        headroom.set(-300L);
        budget.rebalance();

        assertEquals(1_100L, cache.weight);
        assertEquals(1_100L, budget.budgetBytes());
    }

    @Test
    public void pressureThatOutlastsAWholeCycleCuts() {
        AtomicLong headroom = new AtomicLong(0L);
        MemoryBudget budget = new MemoryBudget(headroom::get);
        FakeCache cache = new FakeCache("cache", 1_000L);
        budget.register(cache);
        budget.rebalance();
        budget.startWindow();

        headroom.set(-400L);
        budget.rebalance();
        assertEquals(1_000L, cache.weight);
        budget.startWindow();
        budget.rebalance();

        assertEquals(600L, cache.weight);
    }

    @Test
    public void afterAFullCollectionOnlyItsOwnMeasurementCounts() {
        AtomicLong headroom = new AtomicLong(0L);
        MemoryBudget budget = new MemoryBudget(headroom::get);
        FakeCache cache = new FakeCache("cache", 1_000L);
        budget.register(cache);
        budget.rebalance();

        headroom.set(-400L);
        budget.forgetRoom();
        budget.rebalance();

        assertEquals(600L, cache.weight);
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
    public void aCacheInUseKeepsWhatTheChunksInFlightNeed() {
        AtomicLong headroom = new AtomicLong(0L);
        MemoryBudget budget = new MemoryBudget(headroom::get);
        FakeCache busy = new FakeCache("busy", 500L);
        FakeCache starved = new FakeCache("starved", 500L);
        FakeCache idle = new FakeCache("idle", 500L);
        for (FakeCache cache : List.of(busy, starved, idle)) {
            cache.needed = 120L;
            budget.register(cache);
        }
        headroom.set(-5_000L);
        budget.forgetRoom();
        for (int window = 0; window < 2; window++) {
            busy.meter().hits(1L);
            starved.meter().misses(1L, 10L);
            budget.startWindow();
        }
        busy.meter().hits(1L);
        starved.meter().misses(1L, 10L);

        budget.rebalance();

        assertEquals(0L, budget.budgetBytes());
        assertEquals(120L, busy.weight);
        assertEquals(120L, starved.weight);
        assertEquals(0L, idle.weight);
        assertEquals(240L, budget.retainedBytes());
    }

    @Test
    public void aNewCacheMayHoldWhatTheChunksInFlightNeedOnAFullHeap() {
        MemoryBudget budget = new MemoryBudget(() -> -1_000L);
        FakeCache cache = new FakeCache("cache", 0L);
        cache.needed = 120L;

        budget.register(cache);

        assertEquals(120L, cache.limit);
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

    @Test
    public void aParticipantThatWritesToDiskIsLimitedAfterTheOthers() {
        AtomicLong headroom = new AtomicLong(1_000L);
        MemoryBudget budget = new MemoryBudget(headroom::get);
        FakeCache cache = new FakeCache("cache", 500L);
        List<Long> cacheWeightWhenWriting = new ArrayList<>();
        MemoryBudget.Participant plates = new MemoryBudget.Participant() {
            private final CacheMeter meter = new CacheMeter();

            @Override
            public String name() {
                return "plates";
            }

            @Override
            public long weightBytes() {
                return 100L;
            }

            @Override
            public CacheMeter meter() {
                return meter;
            }

            @Override
            public boolean writesWhatItDrops() {
                return true;
            }

            @Override
            public void limit(long bytes) {
                cacheWeightWhenWriting.add(cache.weight);
            }
        };
        budget.register(plates);
        budget.register(cache);
        cacheWeightWhenWriting.clear();

        headroom.set(-200L);
        budget.rebalance();

        assertEquals(List.of(300L), cacheWeightWhenWriting);
        assertEquals(400L, budget.retainedBytes());
    }

    static final class FakeCache implements MemoryBudget.Participant {
        private final String name;
        private final CacheMeter meter = new CacheMeter();
        private long weight;
        private long needed;
        private long limit;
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
        public long neededBytes() {
            return needed;
        }

        @Override
        public void limit(long bytes) {
            limit = bytes;
            weight = Math.min(weight, bytes);
        }
    }
}
