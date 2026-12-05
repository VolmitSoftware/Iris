package art.arcane.iris.world.history;

/** An inclusive rectangle of block columns. */
record BlockBounds(long minimumX, long minimumZ, long maximumX, long maximumZ) {
    /** The columns of the square keyed by {@code key} on a grid of {@code size}-wide squares. */
    static BlockBounds cell(long key, int size) {
        long minimumX = (long) TerrainCellGrid.cellX(key) * size;
        long minimumZ = (long) TerrainCellGrid.cellZ(key) * size;
        return new BlockBounds(minimumX, minimumZ, minimumX + size - 1L, minimumZ + size - 1L);
    }

    BlockBounds expanded(long width) {
        return new BlockBounds(minimumX - width, minimumZ - width, maximumX + width, maximumZ + width);
    }

    boolean overlaps(BlockBounds other) {
        return maximumX >= other.minimumX && minimumX <= other.maximumX
                && maximumZ >= other.minimumZ && minimumZ <= other.maximumZ;
    }

    boolean contains(long blockX, long blockZ) {
        return blockX >= minimumX && blockX <= maximumX && blockZ >= minimumZ && blockZ <= maximumZ;
    }

    double distanceSquared(BlockBounds other) {
        long x = Math.max(0L, Math.max(minimumX - other.maximumX, other.minimumX - maximumX));
        long z = Math.max(0L, Math.max(minimumZ - other.maximumZ, other.minimumZ - maximumZ));
        return (double) x * x + (double) z * z;
    }

    double distanceSquared(long blockX, long blockZ) {
        long x = Math.max(0L, Math.max(minimumX - blockX, blockX - maximumX));
        long z = Math.max(0L, Math.max(minimumZ - blockZ, blockZ - maximumZ));
        return (double) x * x + (double) z * z;
    }
}
