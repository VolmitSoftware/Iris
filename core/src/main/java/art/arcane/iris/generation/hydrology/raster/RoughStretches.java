package art.arcane.iris.generation.hydrology.raster;

import art.arcane.iris.generation.hydrology.grid.NoiseLayer;
import art.arcane.iris.generation.hydrology.grid.ValueNoise;

/** Where rivers run rough. Rocks, broken shorelines and bare banks share these stretches, so calm water lies between them. */
final class RoughStretches {
    private static final int SCALE = 72;
    private static final double CALM_BELOW = -0.25D;
    private static final double ROUGH_ABOVE = 0.2D;
    private static final long SALT = 0x524f554748L;

    private RoughStretches() {
    }

    /** 0 in a calm stretch, 1 in a rough one. */
    static double at(long seed, int x, int z) {
        return roughness(ValueNoise.at(seed, SALT, x, z, SCALE));
    }

    /** As {@link #at(long, int, int)}, read through a layer from {@link #layer}. */
    static double at(NoiseLayer layer, int x, int z) {
        return roughness(layer.at(x, z, SCALE));
    }

    static NoiseLayer layer(long seed) {
        return new NoiseLayer(seed, SALT);
    }

    private static double roughness(double noise) {
        double share = Math.clamp((noise - CALM_BELOW) / (ROUGH_ABOVE - CALM_BELOW), 0D, 1D);
        return share * share * (3D - 2D * share);
    }
}
