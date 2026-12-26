package art.arcane.iris.generation.datapack.random;

/** The generator of java.util.Random with the numbers that Minecraft draws from it. */
public final class LegacyRandom extends GameRandom {
    private static final long MASK = (1L << 48) - 1L;
    private static final long MULTIPLIER = 25214903917L;
    private static final long INCREMENT = 11L;

    private long state;
    private double spareGaussian = Double.NaN;

    public LegacyRandom(long seed) {
        setSeed(seed);
    }

    /** Keeps the second number of a pair that {@link #nextGaussian} left, as the game's random for carvers does. */
    public void setSeed(long seed) {
        state = (seed ^ MULTIPLIER) & MASK;
    }

    public void setLargeFeatureSeed(long seed, int chunkX, int chunkZ) {
        setSeed(seed);
        long scaleX = nextLong();
        long scaleZ = nextLong();
        setSeed(chunkX * scaleX ^ chunkZ * scaleZ ^ seed);
    }

    private int next(int bits) {
        state = state * MULTIPLIER + INCREMENT & MASK;
        return (int) (state >> 48 - bits);
    }

    @Override
    public int nextInt() {
        return next(32);
    }

    @Override
    public int nextInt(int bound) {
        if (bound <= 0) {
            throw new IllegalArgumentException("Bound must be positive");
        }
        if ((bound & bound - 1) == 0) {
            return (int) ((long) bound * next(31) >> 31);
        }
        int sample;
        int modulo;
        do {
            sample = next(31);
            modulo = sample % bound;
        } while (sample - modulo + (bound - 1) < 0);
        return modulo;
    }

    @Override
    public long nextLong() {
        int upper = next(32);
        int lower = next(32);
        return ((long) upper << 32) + lower;
    }

    @Override
    public boolean nextBoolean() {
        return next(1) != 0;
    }

    @Override
    public float nextFloat() {
        return next(24) * FLOAT_UNIT;
    }

    @Override
    public double nextDouble() {
        int upper = next(26);
        int lower = next(27);
        return (((long) upper << 27) + lower) * DOUBLE_UNIT;
    }

    public double nextGaussian() {
        if (!Double.isNaN(spareGaussian)) {
            double spare = spareGaussian;
            spareGaussian = Double.NaN;
            return spare;
        }
        double x;
        double y;
        double square;
        do {
            x = 2D * nextDouble() - 1D;
            y = 2D * nextDouble() - 1D;
            square = x * x + y * y;
        } while (square >= 1D || square == 0D);
        double scale = Math.sqrt(-2D * Math.log(square) / square);
        spareGaussian = y * scale;
        return x * scale;
    }

    @Override
    public void skip(int count) {
        for (int i = 0; i < count; i++) {
            next(32);
        }
    }

    @Override
    public PositionalRandom forkPositional() {
        return new Positional(nextLong());
    }

    private static final class Positional extends PositionalRandom {
        private final long seed;

        private Positional(long seed) {
            this.seed = seed;
        }

        @Override
        public GameRandom at(int x, int y, int z) {
            return new LegacyRandom(positionSeed(x, y, z) ^ seed);
        }

        @Override
        public GameRandom fromHashOf(String name) {
            return new LegacyRandom(name.hashCode() ^ seed);
        }

        @Override
        public float firstFloat(int x, int y, int z) {
            long state = start(x, y, z);
            return (int) (state >> 24) * FLOAT_UNIT;
        }

        @Override
        public double firstDouble(int x, int y, int z) {
            long first = start(x, y, z);
            long second = first * MULTIPLIER + INCREMENT & MASK;
            return ((first >> 22 << 27) + (second >> 21)) * DOUBLE_UNIT;
        }

        private long start(int x, int y, int z) {
            long state = (positionSeed(x, y, z) ^ seed ^ MULTIPLIER) & MASK;
            return state * MULTIPLIER + INCREMENT & MASK;
        }
    }
}
