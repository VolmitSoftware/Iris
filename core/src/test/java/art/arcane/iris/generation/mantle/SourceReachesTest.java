package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.memory.MemoryBudget;
import art.arcane.iris.generation.stream.ProvisionalSampling;
import org.junit.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;

public class SourceReachesTest {
    private final SourceReaches reaches = new SourceReaches(new MemoryBudget(() -> 1L << 30));
    private final AtomicInteger measured = new AtomicInteger();

    @Test
    public void everyChunkIsMeasuredOnce() {
        for (int round = 0; round < 3; round++) {
            assertEquals(2, at(2));
        }
        assertEquals(1, measured.get());

        reaches.clear();
        assertEquals(1, at(1));
        assertEquals(2, measured.get());
    }

    @Test
    public void anAnswerFromProvisionalTerrainIsNotKept() {
        assertEquals(3, reaches.at(5, -7, (chunkX, chunkZ) -> {
            ProvisionalSampling.mark();
            return 3;
        }));

        assertEquals(1, at(1));
        assertEquals(1, at(2));
    }

    private int at(int reach) {
        return reaches.at(5, -7, (chunkX, chunkZ) -> {
            measured.incrementAndGet();
            return reach;
        });
    }
}
