package art.arcane.iris.generation.hydrology.grid;

public final class CellHash {
    private static final long GOLDEN = 0x9e3779b97f4a7c15L;

    private CellHash() {
    }

    public static long mix(long seed, long salt, int x, int z) {
        return cell(column(layer(seed, salt), x), z);
    }

    /** The part of {@link #mix} that all cells with one seed and salt share. */
    static long layer(long seed, long salt) {
        return avalanche(avalanche(seed ^ GOLDEN) ^ avalanche(salt + GOLDEN));
    }

    /** The part of {@link #mix} that all cells of a layer with one x share. */
    static long column(long layer, int x) {
        return avalanche(layer ^ avalanche(x + GOLDEN));
    }

    static long cell(long column, int z) {
        return avalanche(column ^ avalanche(z + GOLDEN));
    }

    public static double unit(long hash) {
        return (hash >>> 11) * 0x1.0p-53;
    }

    private static long avalanche(long value) {
        long mixed = (value ^ (value >>> 30)) * 0xbf58476d1ce4e5b9L;
        mixed = (mixed ^ (mixed >>> 27)) * 0x94d049bb133111ebL;
        return mixed ^ (mixed >>> 31);
    }
}
