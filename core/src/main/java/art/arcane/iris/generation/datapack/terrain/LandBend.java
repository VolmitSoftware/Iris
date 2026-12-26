package art.arcane.iris.generation.datapack.terrain;

/** How many blocks the ground of a column moves up. */
@FunctionalInterface
public interface LandBend {
    int shift(int blockX, int blockZ);
}
