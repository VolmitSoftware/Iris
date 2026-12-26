package art.arcane.iris.generation.datapack.random;

/** A source of random numbers for each block and each name. */
public abstract class PositionalRandom {
    public abstract GameRandom at(int x, int y, int z);

    public abstract GameRandom fromHashOf(String name);

    /** The first number of {@link #at} without the object. */
    public abstract float firstFloat(int x, int y, int z);

    public abstract double firstDouble(int x, int y, int z);

    static long positionSeed(int x, int y, int z) {
        long seed = (x * 3129871) ^ z * 116129781L ^ y;
        seed = seed * seed * 42317861L + seed * 11L;
        return seed >> 16;
    }
}
