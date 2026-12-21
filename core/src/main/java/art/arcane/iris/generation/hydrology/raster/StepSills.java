package art.arcane.iris.generation.hydrology.raster;

final class StepSills {
    private static final int NO_WATER = Integer.MIN_VALUE;
    private static final int UPPER_NEIGHBOURS_FOR_SOURCE = 2;

    private StepSills() {
    }

    // Minecraft turns flowing water into a source when two horizontal neighbours are sources and the block below
    // is a source. The water falling one block onto a lower surface meets exactly that at an inner corner, and the
    // new source spreads the upper level across the lower pool.
    static boolean innerCorner(int[] head, int[] sides, int cell) {
        int level = head[cell];
        if (level == NO_WATER) {
            return false;
        }
        int upper = 0;
        for (int side : sides) {
            if (head[cell + side] == level + 1) {
                upper++;
            }
        }
        return upper >= UPPER_NEIGHBOURS_FOR_SOURCE;
    }
}
