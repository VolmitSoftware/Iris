package art.arcane.iris.generation.hydrology.raster;

import art.arcane.iris.generation.hydrology.water.Reach;

import java.lang.ref.WeakReference;
import java.util.concurrent.atomic.AtomicReferenceArray;

/** Neighbouring chunks settle overlapping strips of river. Only the river itself is shared.
 * Each chunk still applies its own pond and lake precedence, flooding and steps. */
final class ChannelTiles {
    static final int SHIFT = 2;
    private static final int SIDE = 1 << SHIFT;
    private static final int MASK = SIDE - 1;
    static final Tile LOCAL = new Tile(0, 0, null, 0, 0);
    private final AtomicReferenceArray<Tile> tiles = new AtomicReferenceArray<>(1 << 14);

    Tile tile(int x, int z, Reach reach, int first, int count, WaterLevels.Water river) {
        int minX = x & ~MASK;
        int minZ = z & ~MASK;
        int slot = ((x >> SHIFT) + 239 * (z >> SHIFT)) & (tiles.length() - 1);
        Tile known = tiles.get(slot);
        if (known != null && known.matches(minX, minZ, reach, first, count)) {
            return known;
        }
        Tile tile = new Tile(minX, minZ, reach, first, count);
        tile.fill(river);
        tiles.set(slot, tile);
        return tile;
    }

    /** Published only after all columns are known. The plan can be reclaimed independently. */
    static final class Tile {
        private final int x;
        private final int z;
        private final WeakReference<Reach> owner;
        private final int first;
        private final int count;
        private final int[] levels = new int[SIDE * SIDE];
        private final WaterRole[] roles = new WaterRole[SIDE * SIDE];
        private int rocks;

        private Tile(int x, int z, Reach reach, int first, int count) {
            this.x = x;
            this.z = z;
            this.owner = new WeakReference<>(reach);
            this.first = first;
            this.count = count;
        }

        private boolean matches(int x, int z, Reach reach, int first, int count) {
            return this.x == x && this.z == z && this.first == first && this.count == count && owner.get() == reach;
        }

        private void fill(WaterLevels.Water river) {
            WaterLevels.Column column = new WaterLevels.Column();
            for (int i = 0; i < levels.length; i++) {
                column.dry(false);
                river.sample(x + (i & MASK), z + (i >> SHIFT), column);
                levels[i] = column.level();
                roles[i] = column.role();
                if (column.rock()) {
                    rocks |= 1 << i;
                }
            }
        }

        boolean read(int blockX, int blockZ, WaterLevels.Column column) {
            int i = (blockZ - z) * SIDE + blockX - x;
            if (levels[i] == WaterLevels.DRY) {
                column.dry((rocks & (1 << i)) != 0);
            } else {
                Reach reach = owner.get();
                if (reach == null) {
                    return false;
                }
                column.flowing(levels[i], roles[i], reach);
            }
            return true;
        }
    }
}
