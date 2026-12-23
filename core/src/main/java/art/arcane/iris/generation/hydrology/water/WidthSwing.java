package art.arcane.iris.generation.hydrology.water;

import art.arcane.iris.generation.hydrology.grid.ValueNoise;

final class WidthSwing {
    private static final long SALT_SWING = 0x5749445448535749L;
    private static final int SWING_SCALE_BLOCKS = 64;

    private WidthSwing() {
    }

    static float factor(long seed, float x, float z, float variation) {
        if (variation == 0f) {
            return 1f;
        }
        double swing = ValueNoise.at(seed, SALT_SWING, (int) Math.floor(x), (int) Math.floor(z), SWING_SCALE_BLOCKS);
        return (float) (1D + variation * swing);
    }
}
