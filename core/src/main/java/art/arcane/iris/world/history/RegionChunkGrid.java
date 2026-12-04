package art.arcane.iris.world.history;

/** The 32 by 32 chunk regions that semantic shards and ownership files are keyed by. */
final class RegionChunkGrid {
    static final int CHUNKS_PER_SIDE = 32;
    static final int CHUNK_COUNT = CHUNKS_PER_SIDE * CHUNKS_PER_SIDE;
    static final int MINIMUM_REGION_COORDINATE = Math.floorDiv(Integer.MIN_VALUE, CHUNKS_PER_SIDE);
    static final int MAXIMUM_REGION_COORDINATE = Math.floorDiv(Integer.MAX_VALUE, CHUNKS_PER_SIDE);
    private static final int LOCAL_MASK = CHUNKS_PER_SIDE - 1;
    private static final int SIDE_BITS = 5;

    private RegionChunkGrid() {
    }

    static boolean isRegionCoordinate(int regionCoordinate) {
        return regionCoordinate >= MINIMUM_REGION_COORDINATE && regionCoordinate <= MAXIMUM_REGION_COORDINATE;
    }

    /** Row-major index of a chunk inside its region, x varying fastest. */
    static int chunkIndex(int chunkX, int chunkZ) {
        return (chunkX & LOCAL_MASK) + ((chunkZ & LOCAL_MASK) << SIDE_BITS);
    }

    static long packRegion(int regionX, int regionZ) {
        return ((long) regionX << Integer.SIZE) | (regionZ & 0xFFFFFFFFL);
    }

    static int regionX(long regionKey) {
        return (int) (regionKey >> Integer.SIZE);
    }

    static int regionZ(long regionKey) {
        return (int) regionKey;
    }

    static int compareRegions(int firstX, int firstZ, int secondX, int secondZ) {
        int xComparison = Integer.compare(firstX, secondX);
        if (xComparison != 0) {
            return xComparison;
        }
        return Integer.compare(firstZ, secondZ);
    }

    static int compareRegionKeys(long first, long second) {
        return compareRegions(regionX(first), regionZ(first), regionX(second), regionZ(second));
    }
}
