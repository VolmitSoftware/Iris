package art.arcane.iris.generation.hydrology.grid;

/**
 * {@link ValueNoise} for one reader that goes from column to column and asks for each of them many times. It keeps the last column and
 * the corners of the last cell, so it belongs to one thread.
 */
public final class NoiseLayer {
    private final long layer;
    private int scale;
    private int x;
    private int z;
    private double value;
    private double u;
    private double v;
    private int cellX;
    private int cellZ;
    private double northWest;
    private double northEast;
    private double southWest;
    private double southEast;

    public NoiseLayer(long seed, long salt) {
        this.layer = CellHash.layer(seed, salt);
    }

    /** The same value as {@link ValueNoise#at} with this layer's seed and salt. */
    public double at(int x, int z, int scale) {
        if (this.x == x && this.z == z && this.scale == scale) {
            return value;
        }
        boolean sameX = this.x == x && this.scale == scale;
        boolean sameZ = this.z == z && this.scale == scale;
        int ix = sameX ? cellX : Math.floorDiv(x, scale);
        int iz = sameZ ? cellZ : Math.floorDiv(z, scale);
        if (this.scale != scale || cellX != ix || cellZ != iz) {
            enter(ix, iz);
        }
        if (!sameX) {
            u = ValueNoise.fade((x - ix * scale) / (double) scale);
        }
        if (!sameZ) {
            v = ValueNoise.fade((z - iz * scale) / (double) scale);
        }
        this.scale = scale;
        this.x = x;
        this.z = z;
        value = ValueNoise.blend(northWest, northEast, southWest, southEast, u, v);
        return value;
    }

    private void enter(int ix, int iz) {
        long west = CellHash.column(layer, ix);
        long east = CellHash.column(layer, ix + 1);
        northWest = CellHash.unit(CellHash.cell(west, iz));
        northEast = CellHash.unit(CellHash.cell(east, iz));
        southWest = CellHash.unit(CellHash.cell(west, iz + 1));
        southEast = CellHash.unit(CellHash.cell(east, iz + 1));
        cellX = ix;
        cellZ = iz;
    }
}
