package art.arcane.iris.generation.hydrology.underground;

/** A block position packed into one long. */
final class CavePos {
    private static final int BIAS = 1 << 25;

    private CavePos() {
    }

    static long pack(int x, int y, int z) {
        return ((long) (x + BIAS) << 38) | ((long) (z + BIAS) << 12) | y;
    }

    static int x(long cell) {
        return (int) (cell >>> 38) - BIAS;
    }

    static int y(long cell) {
        return (int) (cell & 4095);
    }

    static int z(long cell) {
        return (int) ((cell >>> 12) & ((1L << 26) - 1)) - BIAS;
    }
}
