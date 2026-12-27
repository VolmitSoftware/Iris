package art.arcane.iris.world.pregen;

import art.arcane.iris.generation.memory.CacheMeter;
import art.arcane.iris.generation.memory.HeapHeadroomMonitor;
import art.arcane.iris.generation.memory.MemoryBudget;
import org.junit.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;

public class RetainedChunkMemoryTest {
    private static final long MAX = 100_000L;

    private final AtomicLong headroom = new AtomicLong(MAX);
    private final MemoryBudget budget = new MemoryBudget(headroom::get);
    private final PregenChunkRetention retention = new PregenChunkRetention(new PregenChunkRetention.Tickets() {
        @Override
        public void retain(int chunkX, int chunkZ) {
        }

        @Override
        public void release(int chunkX, int chunkZ) {
        }
    }, 2, 0, 0, 0, 0);
    private final RetainedChunkMemory memory = new RetainedChunkMemory(retention, budget);

    @Test
    public void theGarbageOfAMarkingCycleDoesNotCountAsChunks() {
        measureOneHundredBytesPerChunk();

        assertEquals(2_500L, memory.weightBytes());
    }

    @Test
    public void unmeasuredChunksAreNotLimited() {
        retention.retainAround(5, 5);

        memory.limit(0L);

        assertEquals(0L, memory.weightBytes());
        assertEquals(25, retention.size());
    }

    @Test
    public void retainedChunksGoBeforeACacheThatSavesWork() {
        Cache cache = new Cache(1_000L);
        budget.register(cache);
        budget.register(memory);
        cache.meter.misses(1L, 1_000L);
        cache.meter.hits(10L);
        measureOneHundredBytesPerChunk();

        headroom.set(-1_500L);
        budget.rebalance();

        assertEquals(1_000L, cache.weight);
        assertEquals(0, retention.size());

        retention.retainAround(5, 5);
        assertEquals("the budget leaves room for ten chunks", 10, retention.size());
    }

    private void measureOneHundredBytesPerChunk() {
        memory.onCollection(collection(10_000L, true));
        retention.retainAround(5, 5);
        memory.onCollection(collection(50_000L, false));
        memory.onCollection(collection(12_500L, false));
        memory.onCollection(collection(40_000L, true));
    }

    private static HeapHeadroomMonitor.Collection collection(long liveBytes, boolean cycleEnded) {
        return new HeapHeadroomMonitor.Collection(liveBytes, MAX, MAX, 0L, 0L, 0L, false, liveBytes, cycleEnded, "G1 Evacuation Pause");
    }

    private static final class Cache implements MemoryBudget.Participant {
        private final CacheMeter meter = new CacheMeter();
        private long weight;

        private Cache(long weight) {
            this.weight = weight;
        }

        @Override
        public String name() {
            return "cache";
        }

        @Override
        public long weightBytes() {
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
