package art.arcane.iris.generation.hydrology.grid;

public final class ValueNoise {
    private ValueNoise() {
    }

    public static double at(long seed, long salt, int x, int z, int scale) {
        int ix = Math.floorDiv(x, scale);
        int iz = Math.floorDiv(z, scale);
        double u = fade(Math.floorMod(x, scale) / (double) scale);
        double v = fade(Math.floorMod(z, scale) / (double) scale);
        double a = CellHash.unit(CellHash.mix(seed, salt, ix, iz));
        double b = CellHash.unit(CellHash.mix(seed, salt, ix + 1, iz));
        double c = CellHash.unit(CellHash.mix(seed, salt, ix, iz + 1));
        double d = CellHash.unit(CellHash.mix(seed, salt, ix + 1, iz + 1));
        return 2D * ((a + (b - a) * u) * (1D - v) + (c + (d - c) * u) * v) - 1D;
    }

    private static double fade(double value) {
        return value * value * value * (value * (value * 6D - 15D) + 10D);
    }
}
