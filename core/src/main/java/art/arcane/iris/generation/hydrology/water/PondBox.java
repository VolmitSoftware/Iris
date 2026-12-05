package art.arcane.iris.generation.hydrology.water;

/** A lattice of ground heights around a pond site, with the shore lift and the bounds the water may fill. */
record PondBox(int originX, int originZ, int width, int depth, int step, float[] ground, float[] lift, boolean[] ocean,
               boolean[] inside) {
    static final int[] AXIS_X = {1, -1, 0, 0};
    static final int[] AXIS_Z = {0, 0, 1, -1};

    boolean escapes(int node) {
        return border(node) || (inside != null && !inside[node]);
    }

    int x(int node) {
        return originX + (node % width) * step;
    }

    int z(int node) {
        return originZ + (node / width) * step;
    }

    boolean border(int node) {
        int i = node % width;
        int j = node / width;
        return i == 0 || j == 0 || i == width - 1 || j == depth - 1;
    }

    int around(int node, int[] out) {
        int i = node % width;
        int j = node / width;
        int count = 0;
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                int ni = i + dx;
                int nj = j + dz;
                if ((dx != 0 || dz != 0) && ni >= 0 && nj >= 0 && ni < width && nj < depth) {
                    out[count++] = nj * width + ni;
                }
            }
        }
        return count;
    }

    int nearest(int blockX, int blockZ) {
        int i = Math.clamp(Math.floorDiv(blockX - originX + (step >> 1), step), 0, width - 1);
        int j = Math.clamp(Math.floorDiv(blockZ - originZ + (step >> 1), step), 0, depth - 1);
        return j * width + i;
    }

    /** The node water poured at {@code start} settles in, stepping to the lowest neighbour until none is lower. */
    int descend(int start) {
        int[] around = new int[8];
        int node = start;
        while (true) {
            int next = node;
            int count = around(node, around);
            for (int index = 0; index < count; index++) {
                if (ground[around[index]] < ground[next]) {
                    next = around[index];
                }
            }
            if (next == node) {
                return node;
            }
            node = next;
        }
    }

    /** The node across {@code axis} from {@code node}, or -1 past the edge. */
    int across(int node, int axis) {
        int ni = node % width + AXIS_X[axis];
        int nj = node / width + AXIS_Z[axis];
        return ni < 0 || nj < 0 || ni >= width || nj >= depth ? -1 : nj * width + ni;
    }
}
