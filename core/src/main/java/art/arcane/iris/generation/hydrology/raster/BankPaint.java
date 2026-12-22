package art.arcane.iris.generation.hydrology.raster;

import art.arcane.iris.generation.hydrology.grid.CellHash;
import art.arcane.iris.generation.hydrology.grid.ValueNoise;

/** How far the bank blocks of a contour channel reach before the biome's own ground takes over, patch by patch instead of along a line. */
public final class BankPaint {
    private static final double SOLID_BLOCKS = 3D;
    private static final double FADE_BLOCKS = 13D;
    private static final double PATCH_SHARE = 0.75D;
    private static final int PATCH_SCALE = 7;
    private static final long SALT = 0x42414e4b5041L;

    private BankPaint() {
    }

    public static boolean covers(long seed, int x, int z, int shoreDistance) {
        double faded = (shoreDistance - SOLID_BLOCKS) / FADE_BLOCKS;
        if (faded <= 0D || faded >= 1D) {
            return faded <= 0D;
        }
        double patch = (ValueNoise.at(seed, SALT, x, z, PATCH_SCALE) + 1D) / 2D;
        double speck = CellHash.unit(CellHash.mix(seed, SALT, x, z));
        return PATCH_SHARE * patch + (1D - PATCH_SHARE) * speck > faded;
    }
}
