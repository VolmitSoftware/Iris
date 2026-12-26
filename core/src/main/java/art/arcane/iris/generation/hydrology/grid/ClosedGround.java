package art.arcane.iris.generation.hydrology.grid;

/** Ground that no water of the plan may touch. It is closed in whole squares, so the coarse and the fine grid agree on it. */
@FunctionalInterface
public interface ClosedGround {
    /** Side of a square in blocks. Each square has a multiple of this in its middle. */
    int SQUARE = 64;
    ClosedGround NONE = (x, z) -> false;

    boolean contains(int x, int z);

    /** Whether any column from the lower to the upper corner is closed. Both corners count. */
    default boolean touches(int minX, int minZ, int maxX, int maxZ) {
        for (long z = minZ; z < (long) maxZ + SQUARE; z += SQUARE) {
            for (long x = minX; x < (long) maxX + SQUARE; x += SQUARE) {
                if (contains((int) Math.min(x, maxX), (int) Math.min(z, maxZ))) {
                    return true;
                }
            }
        }
        return false;
    }
}
