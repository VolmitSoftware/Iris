package art.arcane.iris.generation.land;

import art.arcane.iris.generation.memory.MemoryBudget;
import org.junit.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;

public class LandCacheTest {
    private static final int BYTES = 1000;

    private final MemoryBudget budget = new MemoryBudget(() -> 1L << 30);
    private final AtomicInteger made = new AtomicInteger();

    @Test
    public void everyRepeatedReadCountsForTheBudget() {
        try (LandCache<int[]> cache = cache()) {
            int[] square = cache.get(3, -4);
            for (int read = 0; read < 10; read++) {
                assertSame(square, cache.get(3, -4));
            }
            assertEquals(1, made.get());
            assertEquals(10L, budget.participants().getFirst().meter().hits());
        }
    }

    @Test
    public void nothingStaysWithoutRoom() {
        try (LandCache<int[]> cache = cache()) {
            int[] square = cache.get(3, -4);
            MemoryBudget.Participant participant = budget.participants().getFirst();
            participant.limit(0L);
            assertEquals(0L, participant.weightBytes());
            assertNotSame(square, cache.get(3, -4));
        }
    }

    private LandCache<int[]> cache() {
        return new LandCache<>("Squares", budget, square -> BYTES, (squareX, squareZ) -> new int[]{made.incrementAndGet()});
    }
}
