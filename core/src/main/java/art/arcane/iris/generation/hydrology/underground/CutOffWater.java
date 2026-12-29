package art.arcane.iris.generation.hydrology.underground;

import it.unimi.dsi.fastutil.ints.IntArrayFIFOQueue;

import java.util.Arrays;
import java.util.BitSet;

/** Finds the water of a grotto that rough walls cut off from the sea. */
final class CutOffWater {
    private static final int TILE = 16;
    private static final float MOST = 0.03f;

    private CutOffWater() {
    }

    /** The cave with its cut-off pockets of water turned to rock, or null where they make up too much of it. */
    static WaterCave plug(WaterCave grotto) {
        long[] plugs = pockets(grotto);
        return plugs == null ? null : grotto.plugged(plugs);
    }

    private static long[] pockets(WaterCave grotto) {
        WaterCaveShape whole = new WaterCaveShape(grotto);
        int[] bounds = grotto.bounds();
        int width = bounds[2] - bounds[0] + 1;
        int depth = bounds[3] - bounds[1] + 1;
        int bottom = whole.minY();
        int layers = grotto.level() - bottom + 1;
        BitSet wet = new BitSet(width * depth * layers);
        for (int tileZ = 0; tileZ < depth; tileZ += TILE) {
            for (int tileX = 0; tileX < width; tileX += TILE) {
                int maxX = Math.min(width, tileX + TILE) - 1;
                int maxZ = Math.min(depth, tileZ + TILE) - 1;
                WaterCaveShape shape = whole.scoped(bounds[0] + tileX, bounds[1] + tileZ, bounds[0] + maxX, bounds[1] + maxZ);
                if (shape.empty()) {
                    continue;
                }
                for (int z = tileZ; z <= maxZ; z++) {
                    for (int x = tileX; x <= maxX; x++) {
                        if (!shape.near(bounds[0] + x, bounds[1] + z)) {
                            continue;
                        }
                        WaterCaveShape.Column column = shape.column(bounds[0] + x, bounds[1] + z);
                        for (int layer = 0; layer < layers; layer++) {
                            if (column.inside(bottom + layer)) {
                                wet.set((layer * depth + z) * width + x);
                            }
                        }
                    }
                }
            }
        }
        long total = wet.cardinality();
        int startX = (int) Math.floor(grotto.main().xs()[0]) - bounds[0];
        int startZ = (int) Math.floor(grotto.main().zs()[0]) - bounds[1];
        int start = ((layers - 1) * depth + startZ) * width + startX;
        if (!wet.get(start)) {
            return null;
        }
        IntArrayFIFOQueue frontier = new IntArrayFIFOQueue();
        frontier.enqueue(start);
        wet.clear(start);
        while (!frontier.isEmpty()) {
            int cell = frontier.dequeueInt();
            int x = cell % width;
            int rest = cell / width;
            int z = rest % depth;
            int layer = rest / depth;
            if (x + 1 < width) {
                flood(wet, frontier, cell + 1);
            }
            if (x > 0) {
                flood(wet, frontier, cell - 1);
            }
            if (z + 1 < depth) {
                flood(wet, frontier, cell + width);
            }
            if (z > 0) {
                flood(wet, frontier, cell - width);
            }
            if (layer + 1 < layers) {
                flood(wet, frontier, cell + width * depth);
            }
            if (layer > 0) {
                flood(wet, frontier, cell - width * depth);
            }
        }
        int left = wet.cardinality();
        if (left > MOST * total) {
            return null;
        }
        long[] plugs = new long[left];
        int index = 0;
        for (int cell = wet.nextSetBit(0); cell >= 0; cell = wet.nextSetBit(cell + 1)) {
            int rest = cell / width;
            plugs[index++] = WaterCave.plug(bounds[0] + cell % width, bottom + rest / depth, bounds[1] + rest % depth);
        }
        Arrays.sort(plugs);
        return plugs;
    }

    private static void flood(BitSet wet, IntArrayFIFOQueue frontier, int cell) {
        if (wet.get(cell)) {
            wet.clear(cell);
            frontier.enqueue(cell);
        }
    }
}
