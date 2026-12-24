package art.arcane.iris.generation.mantle;

import art.arcane.volmlib.util.cache.CacheKey;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class AreaChunksTest {
    @Test
    public void overlappingAreasGiveEveryChunkOnceInFirstSeenOrder() {
        Random random = new Random(41);
        for (int round = 0; round < 400; round++) {
            List<ChunkArea> areas = new ArrayList<>();
            LongLinkedOpenHashSet expected = new LongLinkedOpenHashSet();
            for (int count = random.nextInt(6); count > 0; count--) {
                int x = random.nextInt(9) - 4;
                int z = random.nextInt(9) - 4;
                ChunkArea area = new ChunkArea(x, z, x + random.nextInt(5), z + random.nextInt(5));
                areas.add(area);
                for (int chunkX = area.minX(); chunkX <= area.maxX(); chunkX++) {
                    for (int chunkZ = area.minZ(); chunkZ <= area.maxZ(); chunkZ++) {
                        expected.add(CacheKey.key(chunkX, chunkZ));
                    }
                }
            }
            LongArrayList visited = new LongArrayList();
            new AreaChunks(areas).forEachRemaining((long chunk) -> visited.add(chunk));
            assertEquals(new LongArrayList(expected), visited);
        }
    }

    @Test
    public void noAreasMeansNoChunks() {
        assertFalse(new AreaChunks(List.of()).hasNext());
    }
}
