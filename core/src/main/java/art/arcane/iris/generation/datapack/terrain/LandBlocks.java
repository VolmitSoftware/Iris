package art.arcane.iris.generation.datapack.terrain;

/**
 * The land of one chunk before features, at the heights of its own dimension. Blocks are numbers of
 * {@link LandDimension#states} and biomes are numbers of {@link LandDimension#biomes}.
 */
public interface LandBlocks {
    int x();

    int z();

    int minY();

    int height();

    /**
     * Air outside of the land.
     *
     * @param x the place in the chunk, from 0 to 15
     */
    int block(int x, int landY, int z);

    /** The biome of a cell of four blocks, counted from the lowest corner of the chunk. */
    int biome(int cellX, int cellY, int cellZ);

    /** The first height that is free above the highest block of a column, which can be water. */
    int surface(int x, int z);

    /** The first height that is free above the highest solid block of a column. */
    int floor(int x, int z);

    /** Names the fluid blocks that have to begin to flow once the chunk is in the world. */
    void updates(UpdateConsumer consumer);

    @FunctionalInterface
    interface UpdateConsumer {
        void at(int x, int landY, int z);
    }
}
