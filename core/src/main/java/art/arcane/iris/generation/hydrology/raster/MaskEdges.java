package art.arcane.iris.generation.hydrology.raster;

import art.arcane.iris.generation.hydrology.water.PondMask;

import java.util.Arrays;

final class MaskEdges {
    private final Kind kind;
    private int[] squares = new int[64];
    private int[] starts = new int[4];
    private int count;
    private int slots;

    MaskEdges(Kind kind) {
        this.kind = kind;
    }

    void collect(PondMask mask, int minX, int minZ, int maxX, int maxZ) {
        if (slots + 2 > starts.length) {
            starts = Arrays.copyOf(starts, 2 * starts.length);
        }
        starts[slots] = count;
        int step = mask.step();
        int half = step >> 1;
        int margin = kind == Kind.WATER ? 0 : 1;
        int firstI = Math.max(-margin, Math.floorDiv(minX - mask.originX() + half, step));
        int lastI = Math.min(mask.width() - 1 + margin, Math.floorDiv(maxX - mask.originX() + half, step));
        int firstJ = Math.max(-margin, Math.floorDiv(minZ - mask.originZ() + half, step));
        int lastJ = Math.min(mask.depth() - 1 + margin, Math.floorDiv(maxZ - mask.originZ() + half, step));
        for (int j = firstJ; j <= lastJ; j++) {
            int start = Integer.MIN_VALUE;
            for (int i = firstI; i <= lastI; i++) {
                if (edge(mask, i, j)) {
                    if (start == Integer.MIN_VALUE) {
                        start = i;
                    }
                } else if (start != Integer.MIN_VALUE) {
                    appendRun(mask, start, i, j);
                    start = Integer.MIN_VALUE;
                }
            }
            if (start != Integer.MIN_VALUE) {
                appendRun(mask, start, lastI + 1, j);
            }
        }
        slots++;
        starts[slots] = count;
    }

    double distance(int slot, int x, int z) {
        long squared = squared(slot, x, z);
        return squared == Long.MAX_VALUE ? Double.POSITIVE_INFINITY : Math.sqrt(squared);
    }

    long squared(int slot, int x, int z) {
        long best = Long.MAX_VALUE;
        for (int square = starts[slot]; square < starts[slot + 1]; square += 4) {
            long dx = Math.max(0, Math.max(squares[square] - x, x - squares[square + 2]));
            long dz = Math.max(0, Math.max(squares[square + 1] - z, z - squares[square + 3]));
            best = Math.min(best, dx * dx + dz * dz);
        }
        return best;
    }

    /**
     * Squared distances on a regular grid, capped one past the search radius squared.
     * Each edge run only visits the strip of samples that can reach it.
     */
    int[] distances(int slot, int minX, int minZ, int width, int depth, int spacing, int radius) {
        int[] distances = new int[Math.multiplyExact(width, depth)];
        Arrays.fill(distances, radius * radius + 1);
        for (int run = starts[slot]; run < starts[slot + 1]; run += 4) {
            int left = squares[run] - minX;
            int top = squares[run + 1] - minZ;
            int right = squares[run + 2] - minX;
            int bottom = squares[run + 3] - minZ;
            int firstX = Math.max(0, Math.ceilDiv(left - radius, spacing));
            int lastX = Math.min(width - 1, Math.floorDiv(right + radius, spacing));
            int firstZ = Math.max(0, Math.ceilDiv(top - radius, spacing));
            int lastZ = Math.min(depth - 1, Math.floorDiv(bottom + radius, spacing));
            for (int row = firstZ; row <= lastZ; row++) {
                int z = row * spacing;
                int dz = Math.max(0, Math.max(top - z, z - bottom));
                int index = row * width + firstX;
                for (int col = firstX; col <= lastX; col++, index++) {
                    int x = col * spacing;
                    int dx = Math.max(0, Math.max(left - x, x - right));
                    distances[index] = Math.min(distances[index], dx * dx + dz * dz);
                }
            }
        }
        return distances;
    }

    private boolean edge(PondMask mask, int i, int j) {
        boolean set = set(mask, i, j);
        if (set == (kind == Kind.BANK)) {
            return false;
        }
        return set(mask, i + 1, j) != set || set(mask, i - 1, j) != set || set(mask, i, j + 1) != set || set(mask, i, j - 1) != set;
    }

    private boolean set(PondMask mask, int i, int j) {
        return kind == Kind.GROWN_WATER ? mask.grownNode(i, j) : mask.node(i, j);
    }

    private void append(int minX, int minZ, int maxX, int maxZ) {
        if (count + 4 > squares.length) {
            squares = Arrays.copyOf(squares, 2 * squares.length);
        }
        squares[count++] = minX;
        squares[count++] = minZ;
        squares[count++] = maxX;
        squares[count++] = maxZ;
    }

    private void appendRun(PondMask mask, int first, int end, int row) {
        int step = mask.step();
        int half = step >> 1;
        int x = mask.originX() + first * step - half;
        int z = mask.originZ() + row * step - half;
        append(x, z, mask.originX() + end * step - half - 1, z + step - 1);
    }

    enum Kind {
        WATER,
        BANK,
        GROWN_WATER
    }
}
