package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.memory.MemoryBudget;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.stream.ProvisionalSampling;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

public class IslandChunksTest {
    private static final int AREA = 70;

    @Test
    public void everyChunkKeepsItsOwnAnswer() {
        Map<Long, Integer> lookups = new HashMap<>();
        IrisComplex complex = mock(IrisComplex.class, withSettings().stubOnly());
        when(complex.hasFloatingIslands(anyInt(), anyInt())).thenAnswer(call -> {
            int chunkX = call.getArgument(0);
            int chunkZ = call.getArgument(1);
            lookups.merge(key(chunkX, chunkZ), 1, Integer::sum);
            return islands(chunkX, chunkZ);
        });
        IslandChunks chunks = new IslandChunks(new MemoryBudget(() -> 1L << 30));

        for (int round = 0; round < 3; round++) {
            for (int chunkX = -AREA; chunkX < AREA; chunkX++) {
                for (int chunkZ = -AREA; chunkZ < AREA; chunkZ++) {
                    assertEquals(islands(chunkX, chunkZ), chunks.has(complex, chunkX, chunkZ));
                }
            }
        }
        assertEquals(4 * AREA * AREA, lookups.size());
        assertEquals(4 * AREA * AREA, lookups.values().stream().mapToInt(Integer::intValue).sum());
    }

    @Test
    public void anAnswerFromUnplannedGroundIsNotKept() {
        IrisComplex complex = mock(IrisComplex.class);
        when(complex.hasFloatingIslands(3, 4)).thenAnswer(call -> {
            ProvisionalSampling.mark();
            return true;
        }).thenReturn(false);
        IslandChunks chunks = new IslandChunks(new MemoryBudget(() -> 1L << 30));

        assertTrue(chunks.has(complex, 3, 4));
        assertFalse(chunks.has(complex, 3, 4));
    }

    private static boolean islands(int chunkX, int chunkZ) {
        return (chunkX * 31 + chunkZ * 17 & 7) == 0;
    }

    private static long key(int chunkX, int chunkZ) {
        return (long) chunkX << 32 | chunkZ & 0xFFFFFFFFL;
    }
}
