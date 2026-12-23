package art.arcane.iris.generation.hydrology.underground;

/** The three by three chunks a cave feature may read and write around the chunk that places it. */
record CaveReach(int minX, int minZ) {
    private static final int SPAN = 48;

    static CaveReach around(int chunkX, int chunkZ) {
        return new CaveReach((chunkX - 1) << 4, (chunkZ - 1) << 4);
    }

    boolean holds(int x, int z) {
        return x >= minX && x < minX + SPAN && z >= minZ && z < minZ + SPAN;
    }

    /** Blocks from this column to the last one that still has room for a wall outside it. */
    int margin(int x, int z) {
        return Math.min(Math.min(x - minX, minX + SPAN - 1 - x), Math.min(z - minZ, minZ + SPAN - 1 - z)) - 1;
    }

    /** The closest position to x whose box of this radius and its walls stay in reach. */
    int centerX(int x, int radius) {
        return center(x, minX, radius);
    }

    int centerZ(int z, int radius) {
        return center(z, minZ, radius);
    }

    private static int center(int value, int min, int radius) {
        return Math.clamp(value, min + radius + 1, min + SPAN - 2 - radius);
    }
}
