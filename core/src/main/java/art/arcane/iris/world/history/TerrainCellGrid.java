package art.arcane.iris.world.history;

/**
 * The 32 by 32 block cells terrain signatures are sharded by. Cells, super cells and chunks are all keyed by the
 * same packed x/z pair, x in the high half, and ordered by x, then z.
 */
final class TerrainCellGrid {
    static final int CELL_SIZE = 32;
    static final int MAX_CELL_ENTRIES = CELL_SIZE * CELL_SIZE;

    private TerrainCellGrid() {
    }

    static long pack(int x, int z) {
        return ((long) x << Integer.SIZE) | (z & 0xffffffffL);
    }

    static int cellX(long key) {
        return (int) (key >> Integer.SIZE);
    }

    static int cellZ(long key) {
        return (int) key;
    }

    static long cellOf(int blockX, int blockZ) {
        return pack(Math.floorDiv(blockX, CELL_SIZE), Math.floorDiv(blockZ, CELL_SIZE));
    }

    static int compareCoordinates(long first, long second) {
        int xComparison = Integer.compare(cellX(first), cellX(second));
        return xComparison != 0 ? xComparison : Integer.compare(cellZ(first), cellZ(second));
    }
}
