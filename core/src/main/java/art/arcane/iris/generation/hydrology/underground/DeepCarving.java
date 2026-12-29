package art.arcane.iris.generation.hydrology.underground;

/** Tells how a chunk will be carved deep under the ground, before the chunk exists. Heights count from the bottom of the world. */
public interface DeepCarving {
    /** The blocks of the chunk below {@code height}, as {@link CaveVoxel} ordinals ordered by height, z and x. */
    byte[] chunk(int chunkX, int chunkZ, int height);

    /** Optional parallel preparation for a square of independent chunks, in Z-major order.
     * A missing entry is read on the calling thread, where failures are reported as usual. */
    default void prepare(int chunkX, int chunkZ, int side, int height, byte[][] chunks) {
    }

    /** Whether the cave here takes lava, which one with another fluid of its own does not. */
    boolean takesLava(int x, int y, int z);

    /** Whether a structure touches the chunk at or below this height. */
    boolean structureBelow(int chunkX, int chunkZ, int y);
}
