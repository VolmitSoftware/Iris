package art.arcane.iris.generation.hydrology.underground;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertTrue;

/** Every chunk some caves touch, cut one at a time as generation does. */
final class CutCaves {
    @FunctionalInterface
    interface CellCheck {
        void check(int x, int y, int z, byte kind);
    }

    private final Map<Long, WaterCaveRasterizer.Cells> chunks = new HashMap<>();

    CutCaves(List<WaterCave> caves, WaterCaveRasterizer.Exclusion exclusion) {
        for (WaterCave cave : caves) {
            int[] bounds = cave.bounds();
            for (int chunkZ = (bounds[1] >> 4) - 1; chunkZ <= (bounds[3] >> 4) + 1; chunkZ++) {
                for (int chunkX = (bounds[0] >> 4) - 1; chunkX <= (bounds[2] >> 4) + 1; chunkX++) {
                    WaterCaveRasterizer.Cells cells = WaterCaveRasterizer.cells(caves, chunkX, chunkZ, exclusion);
                    if (cells != null) {
                        chunks.put(key(chunkX, chunkZ), cells);
                    }
                }
            }
        }
    }

    byte at(int x, int y, int z) {
        WaterCaveRasterizer.Cells cells = chunks.get(key(x >> 4, z >> 4));
        return cells == null ? WaterCaveRasterizer.NONE : cells.at(x & 15, y, z & 15);
    }

    WaterCave owner(int x, int y, int z) {
        WaterCaveRasterizer.Cells cells = chunks.get(key(x >> 4, z >> 4));
        return cells.caves().get(cells.owner(x & 15, y, z & 15));
    }

    long count(byte wanted) {
        long[] count = new long[1];
        forEach((x, y, z, kind) -> count[0] += kind == wanted ? 1L : 0L);
        return count[0];
    }

    void forEach(CellCheck check) {
        for (Map.Entry<Long, WaterCaveRasterizer.Cells> entry : chunks.entrySet()) {
            int chunkX = (int) (entry.getKey() >> 32);
            int chunkZ = (int) (long) entry.getKey();
            WaterCaveRasterizer.Cells cells = entry.getValue();
            for (int lz = 0; lz < 16; lz++) {
                for (int lx = 0; lx < 16; lx++) {
                    for (int y = cells.minY(); y <= cells.maxY(); y++) {
                        check.check((chunkX << 4) + lx, y, (chunkZ << 4) + lz, cells.at(lx, y, lz));
                    }
                }
            }
        }
    }

    /** Still water has water, rock kept shut or its own falling water on every side and below. */
    void assertWalled() {
        long[] checked = new long[1];
        forEach((x, y, z, kind) -> {
            if (kind != WaterCaveRasterizer.WET) {
                return;
            }
            WaterCave owner = owner(x, y, z);
            for (int[] side : new int[][]{{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, -1, 0}}) {
                int nx = x + side[0];
                int ny = y + side[1];
                int nz = z + side[2];
                byte beside = at(nx, ny, nz);
                boolean held = beside == WaterCaveRasterizer.GUARD
                        || (beside == WaterCaveRasterizer.WET || beside == WaterCaveRasterizer.FALL && side[1] == 0) && owner(nx, ny, nz).equals(owner);
                assertTrue("water at " + x + "," + y + "," + z + " has " + beside + " at " + nx + "," + ny + "," + nz, held);
                checked[0]++;
            }
        });
        assertTrue("checked " + checked[0], checked[0] > 2000L);
    }

    private static long key(int x, int z) {
        return ((long) x << 32) | (z & 0xFFFFFFFFL);
    }
}
