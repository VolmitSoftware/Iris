package art.arcane.iris.generation.datapack.random;

import java.nio.charset.StandardCharsets;

/** Xoroshiro128++ with the seeding of Minecraft. */
public final class XoroshiroRandom extends GameRandom {
    private static final long SILVER_RATIO = 7640891576956012809L;
    private static final long GOLDEN_RATIO = -7046029254386353131L;

    private long low;
    private long high;

    public XoroshiroRandom(long seed) {
        this(mix(seed ^ SILVER_RATIO), mix((seed ^ SILVER_RATIO) + GOLDEN_RATIO));
    }

    private XoroshiroRandom(long low, long high) {
        boolean empty = (low | high) == 0L;
        this.low = empty ? GOLDEN_RATIO : low;
        this.high = empty ? SILVER_RATIO : high;
    }

    private static long mix(long value) {
        long mixed = (value ^ value >>> 30) * -4658895280553007687L;
        mixed = (mixed ^ mixed >>> 27) * -7723592293110705685L;
        return mixed ^ mixed >>> 31;
    }

    @Override
    public long nextLong() {
        long oldLow = low;
        long oldHigh = high ^ oldLow;
        long result = Long.rotateLeft(oldLow + high, 17) + oldLow;
        low = Long.rotateLeft(oldLow, 49) ^ oldHigh ^ oldHigh << 21;
        high = Long.rotateLeft(oldHigh, 28);
        return result;
    }

    @Override
    public int nextInt() {
        return (int) nextLong();
    }

    @Override
    public int nextInt(int bound) {
        if (bound <= 0) {
            throw new IllegalArgumentException("Bound must be positive");
        }
        long product = (nextLong() & 0xFFFFFFFFL) * bound;
        if ((product & 0xFFFFFFFFL) < bound) {
            int threshold = Integer.remainderUnsigned(-bound, bound);
            while ((product & 0xFFFFFFFFL) < threshold) {
                product = (nextLong() & 0xFFFFFFFFL) * bound;
            }
        }
        return (int) (product >> 32);
    }

    @Override
    public boolean nextBoolean() {
        return (nextLong() & 1L) != 0L;
    }

    @Override
    public float nextFloat() {
        return (float) (nextLong() >>> 40) * FLOAT_UNIT;
    }

    @Override
    public double nextDouble() {
        return (nextLong() >>> 11) * DOUBLE_UNIT;
    }

    @Override
    public void skip(int count) {
        for (int i = 0; i < count; i++) {
            nextLong();
        }
    }

    @Override
    public PositionalRandom forkPositional() {
        long seedLow = nextLong();
        long seedHigh = nextLong();
        return new Positional(seedLow, seedHigh);
    }

    private static final class Positional extends PositionalRandom {
        private final long seedLow;
        private final long seedHigh;

        private Positional(long seedLow, long seedHigh) {
            this.seedLow = seedLow;
            this.seedHigh = seedHigh;
        }

        @Override
        public GameRandom at(int x, int y, int z) {
            return new XoroshiroRandom(positionSeed(x, y, z) ^ seedLow, seedHigh);
        }

        @Override
        public GameRandom fromHashOf(String name) {
            byte[] hash = Digests.md5(name.getBytes(StandardCharsets.UTF_8));
            return new XoroshiroRandom(bigEndian(hash, 0) ^ seedLow, bigEndian(hash, 8) ^ seedHigh);
        }

        private static long bigEndian(byte[] bytes, int offset) {
            long value = 0L;
            for (int i = 0; i < 8; i++) {
                value = value << 8 | bytes[offset + i] & 0xFFL;
            }
            return value;
        }

        @Override
        public float firstFloat(int x, int y, int z) {
            return (float) (firstLong(x, y, z) >>> 40) * FLOAT_UNIT;
        }

        @Override
        public double firstDouble(int x, int y, int z) {
            return (firstLong(x, y, z) >>> 11) * DOUBLE_UNIT;
        }

        private long firstLong(int x, int y, int z) {
            long low = positionSeed(x, y, z) ^ seedLow;
            long high = seedHigh;
            if ((low | high) == 0L) {
                low = GOLDEN_RATIO;
                high = SILVER_RATIO;
            }
            return Long.rotateLeft(low + high, 17) + low;
        }
    }
}
