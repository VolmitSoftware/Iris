package art.arcane.iris.generation.memory;

import art.arcane.iris.generation.cache.ConcurrentClockCache;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.junit.Test;

import java.lang.management.MemoryUsage;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertTrue;

public class MemoryBudgetHarnessTest {
    private static final long MIB = 1L << 20;
    private static final long MAX = 64L * MIB;
    private static final int VALUE_BYTES = 64 * 1024;

    @Test
    public void registeredCachesFallBackUnderAHeapDerivedBudget() {
        HeapHeadroomMonitor monitor = new HeapHeadroomMonitor(HeapSetpointTest.flags(Map.of(
                "UseG1GC", "true",
                "G1ReservePercent", "50")), Set.of("Old"), Set.of("Old"), 0L, MAX, 0);
        MemoryBudget budget = new MemoryBudget(monitor::headroomBytes);

        ConcurrentClockCache<byte[]> clock = new ConcurrentClockCache<>(ConcurrentClockCache.WAYS);
        CacheMeter clockMeter = new CacheMeter();
        ClockCacheParticipant<byte[]> clockParticipant = new ClockCacheParticipant<>("clock", clock,
                (byte[] value) -> value.length, VALUE_BYTES, clockMeter);
        Cache<Long, byte[]> caffeine = Caffeine.newBuilder()
                .maximumWeight(Long.MAX_VALUE)
                .weigher((Long key, byte[] value) -> value.length)
                .executor(Runnable::run)
                .build();
        CacheMeter caffeineMeter = new CacheMeter();
        CaffeineParticipant caffeineParticipant = new CaffeineParticipant("caffeine", () -> caffeine, caffeineMeter);
        budget.register(clockParticipant);
        budget.register(caffeineParticipant);

        clockParticipant.limit(MAX);
        for (long key = 0L; key < 320L; key++) {
            clock.putIfAbsent(key, new byte[VALUE_BYTES]);
            caffeine.put(key, new byte[VALUE_BYTES]);
        }
        clockMeter.misses(320L, 320L * 1_000L);
        caffeineMeter.misses(320L, 320L * 100L);
        caffeineMeter.hits(50L);
        clockMeter.hits(50L);
        long cached = clockParticipant.weightBytes() + caffeineParticipant.weightBytes();
        long setpoint = monitor.setpointBytes();
        assertTrue("caches must start past the budget", cached > setpoint);

        long uncached = 8L * MIB;
        long liveMib = (uncached + cached) / MIB;
        monitor.record("G1 Young Generation", "G1 Evacuation Pause",
                Map.of("Old", new MemoryUsage(0L, liveMib * MIB, MAX, MAX)),
                Map.of("Old", new MemoryUsage(0L, liveMib * MIB, MAX, MAX)), MAX, 0L);
        budget.rebalance();

        long retained = clockParticipant.weightBytes() + caffeineParticipant.weightBytes();
        assertTrue("retained " + retained + " over budget " + budget.budgetBytes(), retained <= budget.budgetBytes());
        assertTrue(budget.budgetBytes() <= setpoint - uncached + MIB);
        assertTrue("the cheaper cache to rebuild gives up its bytes first",
                caffeineParticipant.weightBytes() <= clockParticipant.weightBytes());
    }
}
