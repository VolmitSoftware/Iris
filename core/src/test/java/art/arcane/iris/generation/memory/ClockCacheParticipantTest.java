package art.arcane.iris.generation.memory;

import art.arcane.iris.generation.cache.ConcurrentClockCache;
import org.junit.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class ClockCacheParticipantTest {
    private final AtomicInteger weighings = new AtomicInteger();

    private ClockCacheParticipant<Integer> participant(ConcurrentClockCache<Integer> cache) {
        return new ClockCacheParticipant<>("test", cache, (Integer value) -> {
            weighings.incrementAndGet();
            return value;
        }, 1L, new CacheMeter());
    }

    private static ConcurrentClockCache<Integer> filled(int capacity, int entries) {
        ConcurrentClockCache<Integer> cache = new ConcurrentClockCache<>(capacity);
        for (int key = 0; key < entries; key++) {
            cache.putIfAbsent(key, 1000 + key % 7 * 500);
        }
        return cache;
    }

    @Test
    public void smallCachesAreWeighedExactly() {
        ConcurrentClockCache<Integer> cache = filled(400, 200);
        long[] values = new long[1];
        cache.forEach((Integer value) -> values[0] += value);
        int entries = cache.size();

        long weight = participant(cache).weightBytes();

        assertEquals(values[0] + entries * 4L * Long.BYTES + cache.capacity() / ConcurrentClockCache.WAYS * (long) Long.BYTES, weight);
        assertEquals(entries, weighings.get());
    }

    @Test
    public void largeCachesAreWeighedFromAShareOfTheirEntries() {
        ConcurrentClockCache<Integer> cache = filled(200_000, 120_000);
        long[] values = new long[1];
        cache.forEach((Integer value) -> values[0] += value);
        int entries = cache.size();
        long exact = values[0] + entries * 4L * Long.BYTES + cache.capacity() / ConcurrentClockCache.WAYS * (long) Long.BYTES;
        ClockCacheParticipant<Integer> participant = participant(cache);

        for (int round = 0; round < 60; round++) {
            weighings.set(0);
            assertEquals(1D, participant.weightBytes() / (double) exact, 0.1D);
            assertTrue(weighings.get() < entries / 20);
        }
    }

    @Test
    public void aLimitUnderTheWeightShrinksTheCache() {
        ConcurrentClockCache<Integer> cache = filled(200_000, 120_000);
        ClockCacheParticipant<Integer> participant = participant(cache);
        long weight = participant.weightBytes();

        participant.limit(weight / 2L);

        assertTrue(participant.weightBytes() < weight * 6L / 10L);
    }

    @Test
    public void theNeededBytesHoldTheNeededEntries() {
        for (int entries : new int[]{0, 3, 5_000}) {
            ConcurrentClockCache<Integer> cache = filled(entries + ConcurrentClockCache.WAYS, entries);
            ClockCacheParticipant<Integer> participant = new ClockCacheParticipant<>("test", cache, (Integer value) -> value,
                    1_000L, 160, new CacheMeter());

            participant.limit(participant.neededBytes());

            assertEquals(160, cache.capacity());
        }
    }
}
