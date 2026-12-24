package art.arcane.iris.generation.mantle;

import art.arcane.iris.structure.layout.LayoutBounds;
import org.junit.Test;

import java.util.HashSet;
import java.util.Random;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class ClearedObjectsTest {
    private static final int MAXIMUM = 51;

    @Test
    public void aSiteAmongNoObjectsTouchesItsOwnColumns() {
        LayoutBounds ground = new LayoutBounds(-20, 5, 37, 44);

        assertEquals(ground, ClearedObjects.touchedBy(ground, MAXIMUM, (int chunkX, int chunkZ) -> 0));
    }

    @Test
    public void anObjectThatReachesTheSiteIsTouchedToItsFarSide() {
        LayoutBounds ground = new LayoutBounds(0, 0, 31, 31);

        assertEquals(new LayoutBounds(0, -10, 31 + 2 * 10, 31),
                ClearedObjects.touchedBy(ground, MAXIMUM, (int chunkX, int chunkZ) -> chunkX == 2 && chunkZ == 0 ? 10 : 0));
        assertEquals(new LayoutBounds(16 - 40, -16 - 40, 31 + 40, 39),
                ClearedObjects.touchedBy(ground, MAXIMUM, (int chunkX, int chunkZ) -> chunkX == 1 && chunkZ == -1 ? 40 : 0));
    }

    @Test
    public void anObjectThatStopsShortOfTheSiteDoesNotCount() {
        LayoutBounds ground = new LayoutBounds(0, 0, 31, 31);

        assertEquals(ground, ClearedObjects.touchedBy(ground, MAXIMUM, (int chunkX, int chunkZ) -> chunkX == 3 ? 16 : 0));
        assertEquals(new LayoutBounds(0, 16 - 17, 31 + 2 * 17, 31 + 17),
                ClearedObjects.touchedBy(ground, MAXIMUM, (int chunkX, int chunkZ) -> chunkX == 3 && chunkZ == 1 ? 17 : 0));
    }

    @Test
    public void everyBlockOfAnObjectOverTheSiteIsInside() {
        Random random = new Random(7L);
        for (int run = 0; run < 200; run++) {
            int minX = random.nextInt(200) - 100;
            int minZ = random.nextInt(200) - 100;
            LayoutBounds ground = new LayoutBounds(minX, minZ, minX + random.nextInt(90), minZ + random.nextInt(90));
            long seed = random.nextLong();
            ClearedObjects.SourceReach reach = (int chunkX, int chunkZ) ->
                    new Random(seed ^ chunkX * 341_873_128L ^ chunkZ * 132_897_987L).nextInt(MAXIMUM + 1);
            LayoutBounds touched = ClearedObjects.touchedBy(ground, MAXIMUM, reach);
            for (int sample = 0; sample < 500; sample++) {
                int x = ground.minX() - MAXIMUM + random.nextInt(ground.width() + 2 * MAXIMUM);
                int z = ground.minZ() - MAXIMUM + random.nextInt(ground.depth() + 2 * MAXIMUM);
                int blocks = reach.at(x >> 4, z >> 4);
                LayoutBounds object = new LayoutBounds(x - blocks, z - blocks, x + blocks, z + blocks);
                if (object.intersects(ground, 0)) {
                    assertTrue(ground + " " + object, touched.contains(object));
                }
            }
        }
    }

    @Test
    public void onlyTheChunksThatCanChangeTheAnswerAreLookedUp() {
        Set<String> asked = new HashSet<>();
        LayoutBounds ground = new LayoutBounds(0, 0, 255, 255);

        ClearedObjects.touchedBy(ground, 16, (int chunkX, int chunkZ) -> {
            asked.add(chunkX + "," + chunkZ);
            return 0;
        });

        assertEquals(18 * 18 - 14 * 14, asked.size());
    }
}
