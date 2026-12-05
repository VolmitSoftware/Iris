package art.arcane.iris.probe;

import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.Assert.assertEquals;

public class CavePoolCountTest {
    private static final int HEIGHT = 64;
    private static final int OPEN = 1;
    private static final int FLUID_OR_AIR = 2;
    private static final int GRAVITY = 3;
    private static final int WATERLOGGABLE = 4;

    @Test
    public void poolCountsOfASyntheticSurveyKeepTheirValues() {
        Map<Long, CavePoolProbe.ChunkRecord> chunks = new HashMap<>();
        for (int chunkZ = -1; chunkZ <= 1; chunkZ++) {
            for (int chunkX = -1; chunkX <= 1; chunkX++) {
                chunks.put(chunkKey(chunkX, chunkZ), record(chunkX, chunkZ));
            }
        }
        List<CavePoolProbe.Cell> pool = new ArrayList<>();
        for (int z = 2; z <= 5; z++) {
            for (int x = 2; x <= 5; x++) {
                pool.add(new CavePoolProbe.Cell(position(x, 10, z), "minecraft:water"));
            }
        }
        pool.add(new CavePoolProbe.Cell(position(3, 11, 3), "minecraft:water"));
        for (int x = 14; x <= 17; x++) {
            pool.add(new CavePoolProbe.Cell(position(x, 20, 8), "minecraft:lava"));
        }
        pool.add(new CavePoolProbe.Cell(position(8, 30, 12), "minecraft:water"));
        Map<String, Integer> replaced = new TreeMap<>(Map.of("minecraft:stone", 3));
        CavePoolProbe.Survey survey = new CavePoolProbe.Survey(Map.of(1L, 2L, 3L, 4L), chunks, pool, replaced, 5);

        CavePoolProbe.Counts counts = CavePoolProbe.count(survey, new CavePoolProbe.Area(0, 0, 0, 0));

        assertEquals("Counts[chunks=2, pools=3, checked=20, guards=5, fluids={minecraft:lava=1, minecraft:water=2}, areas=[1, 4, 16], depths=[1, 1, 2], chunkSpans={1=2, 2=1}, airLeaks=2, openLeaks=5, skyLeaks=4, foreignFluid=15, waterloggableWalls=9, unsupportedGravity=11, fluidAbove=1, gravityCeilings=1, replaced={minecraft:stone=3}, examples=[3,10,2->3,10,1, waterloggable 3,9,2, gravity 4,10,1, 4,10,2->4,9,2, gravity 4,11,2, 5,10,2->5,10,1, 5,10,2->5,9,2, 2,10,3->1,10,3, waterloggable 4,9,3, gravity 5,11,3, gravity 1,10,4, gravity 2,11,4]]", counts.toString());
    }

    private static CavePoolProbe.ChunkRecord record(int chunkX, int chunkZ) {
        long[] open = new long[HEIGHT * 256 / 64];
        long[] fluidOrAir = new long[open.length];
        long[] gravity = new long[open.length];
        long[] waterloggable = new long[open.length];
        int[] roof = new int[256];
        for (int localZ = 0; localZ < 16; localZ++) {
            for (int localX = 0; localX < 16; localX++) {
                int x = (chunkX << 4) + localX;
                int z = (chunkZ << 4) + localZ;
                roof[(localZ << 4) | localX] = 10 + Math.floorMod(x * 3 + z, 7) * 4;
                for (int y = 0; y < HEIGHT; y++) {
                    int index = (y << 8) | (localZ << 4) | localX;
                    set(open, index, marked(x, y, z, OPEN, 5));
                    set(fluidOrAir, index, marked(x, y, z, FLUID_OR_AIR, 3));
                    set(gravity, index, marked(x, y, z, GRAVITY, 2));
                    set(waterloggable, index, marked(x, y, z, WATERLOGGABLE, 6));
                }
            }
        }
        return new CavePoolProbe.ChunkRecord(open, fluidOrAir, gravity, waterloggable, roof);
    }

    private static boolean marked(int x, int y, int z, int salt, int every) {
        return Math.floorMod(x * 73856093 ^ y * 19349663 ^ z * 83492791 ^ salt * 2654435761L, every) == 0;
    }

    private static void set(long[] bits, int index, boolean value) {
        if (value) {
            bits[index >>> 6] |= 1L << (index & 63);
        }
    }

    private static long chunkKey(int chunkX, int chunkZ) {
        return ((long) chunkX << 32) ^ (chunkZ & 0xffffffffL);
    }

    private static long position(int x, int y, int z) {
        return ((long) (x + (1 << 25)) << 38) | ((long) (z + (1 << 25)) << 12) | (y & 4095);
    }
}
