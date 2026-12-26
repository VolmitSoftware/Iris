package art.arcane.iris.generation.datapack.random;

/** The random numbers of Minecraft. */
public abstract class GameRandom {
    static final float FLOAT_UNIT = 0x1.0p-24F;
    static final double DOUBLE_UNIT = 0x1.0p-53D;

    public static GameRandom create(boolean legacy, long seed) {
        return legacy ? new LegacyRandom(seed) : new XoroshiroRandom(seed);
    }

    public abstract int nextInt();

    public abstract int nextInt(int bound);

    public abstract long nextLong();

    public abstract boolean nextBoolean();

    public abstract float nextFloat();

    public abstract double nextDouble();

    public abstract void skip(int count);

    public abstract PositionalRandom forkPositional();

    public final int nextIntBetweenInclusive(int min, int max) {
        return nextInt(max - min + 1) + min;
    }
}
