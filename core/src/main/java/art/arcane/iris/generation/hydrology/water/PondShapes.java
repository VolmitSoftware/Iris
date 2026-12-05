package art.arcane.iris.generation.hydrology.water;

import static art.arcane.iris.generation.hydrology.water.PondBox.AXIS_X;
import static art.arcane.iris.generation.hydrology.water.PondBox.AXIS_Z;

/** The checks and masks drawn from the nodes a flood wetted in a pond box. */
final class PondShapes {
    static final int LAKE_STEP = 16;

    private PondShapes() {
    }

    static boolean contained(PondBox box, float[] ground, boolean[] wet, int level) {
        for (int node = 0; node < wet.length; node++) {
            if (!wet[node]) {
                continue;
            }
            int i = node % box.width();
            int j = node / box.width();
            if (i == 0 || j == 0 || i == box.width() - 1 || j == box.depth() - 1) {
                return false;
            }
            for (int axis = 0; axis < AXIS_X.length; axis++) {
                int neighbour = (j + AXIS_Z[axis]) * box.width() + i + AXIS_X[axis];
                if (!wet[neighbour] && ground[neighbour] < level) {
                    return false;
                }
            }
        }
        return true;
    }

    static PondMask mask(PondBox box, float[] ground, boolean[] wet, int level) {
        int minI = Integer.MAX_VALUE;
        int minJ = Integer.MAX_VALUE;
        int maxI = Integer.MIN_VALUE;
        int maxJ = Integer.MIN_VALUE;
        for (int node = 0; node < wet.length; node++) {
            if (wet[node]) {
                minI = Math.min(minI, node % box.width());
                maxI = Math.max(maxI, node % box.width());
                minJ = Math.min(minJ, node / box.width());
                maxJ = Math.max(maxJ, node / box.width());
            }
        }
        minI = Math.max(0, minI - 1);
        minJ = Math.max(0, minJ - 1);
        maxI = Math.min(box.width() - 1, maxI + 1);
        maxJ = Math.min(box.depth() - 1, maxJ + 1);
        if (box.step() < LAKE_STEP) {
            return shorelineMask(box, ground, wet, level, new Extent(minI, minJ, maxI, maxJ));
        }
        int width = maxI - minI + 1;
        int depth = maxJ - minJ + 1;
        long[] bits = new long[(width * depth + 63) >>> 6];
        for (int j = minJ; j <= maxJ; j++) {
            for (int i = minI; i <= maxI; i++) {
                if (wet[j * box.width() + i]) {
                    int index = (j - minJ) * width + (i - minI);
                    bits[index >>> 6] |= 1L << index;
                }
            }
        }
        return new PondMask(box.originX() + minI * box.step(), box.originZ() + minJ * box.step(), box.step(), width, depth, bits);
    }

    private static PondMask shorelineMask(PondBox box, float[] ground, boolean[] wet, int level, Extent extent) {
        int minI = extent.minI();
        int minJ = extent.minJ();
        int step = box.step();
        int half = step >> 1;
        int width = (extent.maxI() - minI + 1) * step;
        int depth = (extent.maxJ() - minJ + 1) * step;
        long[] bits = new long[(width * depth + 63) >>> 6];
        for (int z = 0; z < depth; z++) {
            int sampleZ = minJ * step + z - half;
            int j = Math.floorDiv(sampleZ, step);
            if (j < 0 || j + 1 >= box.depth()) {
                continue;
            }
            float v = Math.floorMod(sampleZ, step) / (float) step;
            for (int x = 0; x < width; x++) {
                int sampleX = minI * step + x - half;
                int i = Math.floorDiv(sampleX, step);
                if (i < 0 || i + 1 >= box.width()) {
                    continue;
                }
                float u = Math.floorMod(sampleX, step) / (float) step;
                int node = j * box.width() + i;
                if (!wet[node] && !wet[node + 1] && !wet[node + box.width()] && !wet[node + box.width() + 1]) {
                    continue;
                }
                float first = lifted(box, ground, node) * (1f - u) + lifted(box, ground, node + 1) * u;
                float second = lifted(box, ground, node + box.width()) * (1f - u)
                        + lifted(box, ground, node + box.width() + 1) * u;
                if (first * (1f - v) + second * v < level) {
                    int index = z * width + x;
                    bits[index >>> 6] |= 1L << index;
                }
            }
        }
        return new PondMask(box.originX() + minI * step - half, box.originZ() + minJ * step - half, 1, width, depth, bits);
    }

    static float lowestWet(float[] ground, boolean[] wet) {
        float lowest = Float.POSITIVE_INFINITY;
        for (int node = 0; node < wet.length; node++) {
            if (wet[node]) {
                lowest = Math.min(lowest, ground[node]);
            }
        }
        return lowest;
    }

    private static float lifted(PondBox box, float[] ground, int node) {
        return ground[node] - box.lift()[node];
    }

    /** Node bounds of the wetted nodes grown by one, both ends inclusive. */
    private record Extent(int minI, int minJ, int maxI, int maxJ) {
    }
}
