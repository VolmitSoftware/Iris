package art.arcane.iris.generation.land;

/** Which columns are land of a dimension and how the ground bends at their border. All heights are world Y. */
public interface LandPlan {
    /** The owner of a column that Iris makes. */
    int IRIS = -1;

    enum Reach {
        /** All Iris, and no land is near. */
        IRIS,
        /** All Iris, but its ground bends towards land. */
        BESIDE,
        /** Columns of both. */
        MIXED,
        /** All land. */
        LAND
    }

    /** The most blocks from a border at which the ground still bends. */
    int border();

    /** Cheap. Ask it before anything else. */
    Reach reach(int chunkX, int chunkZ);

    /** {@link Land#id} or {@link #IRIS}, the same in each cell of 4 x 4 blocks. */
    int owner(int blockX, int blockZ);

    /** The same as {@link #owner} for places far apart. It remembers nothing around them. */
    default int single(int blockX, int blockZ) {
        return owner(blockX, blockZ);
    }

    /** Whether any column from the lower to the upper corner is land. Both corners count. */
    boolean touches(int minX, int minZ, int maxX, int maxZ);

    /** Blocks to the nearest column of the other side: 1 right at the border, {@link Integer#MAX_VALUE} out of reach. */
    int distance(int blockX, int blockZ);

    /** How far the ground of a land column moves up, without the offset of its land. 0 for Iris columns. */
    int shift(int blockX, int blockZ);

    /** The bent ground of an Iris column. */
    double irisHeight(int blockX, int blockZ, double natural);

    /** How much water Iris may put here: 0 in land and next to it, 1 from 16 blocks on. */
    double waterWeight(int blockX, int blockZ);
}
