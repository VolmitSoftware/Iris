package art.arcane.iris.generation.hydrology.underground;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.BitSet;

/**
 * The water a grotto's shape would hold cut off from the sea. Flooding inward from the mouth at sea level, whatever
 * stays dry must be a small enough share to plug; otherwise the grotto is refused.
 */
final class GrottoCutOff {
    private static final float CUT_OFF_SHARE = 0.03f;

    private GrottoCutOff() {
    }

    /** The cells to plug, sorted, or null when the shape does not reach the sea or too much is cut off. */
    static long[] plugs(Grotto grotto, int sea) {
        GrottoShape shape = new GrottoShape(grotto);
        int[] bounds = grotto.bounds();
        int width = bounds[2] - bounds[0] + 1;
        int depth = bounds[3] - bounds[1] + 1;
        int bottom = shape.minY();
        int layers = sea - bottom + 1;
        BitSet wet = new BitSet(width * depth * layers);
        long total = 0L;
        for (int z = 0; z < depth; z++) {
            for (int x = 0; x < width; x++) {
                if (shape.near(bounds[0] + x, bounds[1] + z)) {
                    for (int layer = 0; layer < layers; layer++) {
                        if (shape.inside(bounds[0] + x, bottom + layer, bounds[1] + z)) {
                            wet.set((layer * depth + z) * width + x);
                            total++;
                        }
                    }
                }
            }
        }
        int startX = (int) Math.floor(grotto.xs()[0]) - bounds[0];
        int startZ = (int) Math.floor(grotto.zs()[0]) - bounds[1];
        int start = ((layers - 1) * depth + startZ) * width + startX;
        if (!wet.get(start)) {
            return null;
        }
        ArrayDeque<Integer> frontier = new ArrayDeque<>();
        frontier.add(start);
        wet.clear(start);
        while (!frontier.isEmpty()) {
            int cell = frontier.poll();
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
        if (left > CUT_OFF_SHARE * total) {
            return null;
        }
        long[] plugs = new long[left];
        int index = 0;
        for (int cell = wet.nextSetBit(0); cell >= 0; cell = wet.nextSetBit(cell + 1)) {
            int rest = cell / width;
            plugs[index++] = Grotto.plug(bounds[0] + cell % width, bottom + rest / depth, bounds[1] + rest % depth);
        }
        Arrays.sort(plugs);
        return plugs;
    }

    private static void flood(BitSet wet, ArrayDeque<Integer> frontier, int cell) {
        if (wet.get(cell)) {
            wet.clear(cell);
            frontier.add(cell);
        }
    }
}
