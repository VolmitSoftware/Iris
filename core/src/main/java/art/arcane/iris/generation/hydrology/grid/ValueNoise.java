package art.arcane.iris.generation.hydrology.grid;

public final class ValueNoise {
    private ValueNoise() {
    }

    public static double at(long seed, long salt, int x, int z, int scale) {
        int ix = Math.floorDiv(x, scale);
        int iz = Math.floorDiv(z, scale);
        double u = fade(Math.floorMod(x, scale) / (double) scale);
        double v = fade(Math.floorMod(z, scale) / (double) scale);
        long layer = CellHash.layer(seed, salt);
        long west = CellHash.column(layer, ix);
        long east = CellHash.column(layer, ix + 1);
        return blend(CellHash.unit(CellHash.cell(west, iz)), CellHash.unit(CellHash.cell(east, iz)),
                CellHash.unit(CellHash.cell(west, iz + 1)), CellHash.unit(CellHash.cell(east, iz + 1)), u, v);
    }

    static double blend(double a, double b, double c, double d, double u, double v) {
        return 2D * ((a + (b - a) * u) * (1D - v) + (c + (d - c) * u) * v) - 1D;
    }

    static double fade(double value) {
        return value * value * value * (value * (value * 6D - 15D) + 10D);
    }
}
