package art.arcane.iris.generation.hydrology.raster;

import art.arcane.iris.generation.hydrology.grid.ValueNoise;
import art.arcane.iris.generation.hydrology.water.HydrologyTier;

final class Floodplain {
    private static final int SWING_SCALE = 48;
    private static final long SALT = 0x464c4f4f44504cL;

    private Floodplain() {
    }

    static double width(long seed, HydrologyTier.Form form, double inside, int x, int z) {
        if (form.floodplain() == 0) {
            return 0D;
        }
        double swing = 1D + HydrologyTier.FLOODPLAIN_SWING * ValueNoise.at(seed, SALT, x, z, SWING_SCALE);
        return form.floodplain() * (1D + form.bendAsymmetry() * inside) * swing;
    }
}
