package art.arcane.iris.generation.hydrology.grid;

/** The cave passages of a pack that dry tunnels may lead into. Heights count from the bottom of the world. */
public interface CavePassages {
    CavePassages NONE = (chunkX, chunkZ, surface, lowest, highest, opened) -> {
    };

    /**
     * Names the open blocks of a chunk between two heights, both included.
     *
     * @param surface ground height of each column, indexed as {@code localX << 4 | localZ}
     */
    void open(int chunkX, int chunkZ, int[] surface, int lowest, int highest, Opened opened);

    @FunctionalInterface
    interface Opened {
        void open(int localX, int y, int localZ);
    }
}
