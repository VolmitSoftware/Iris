package art.arcane.iris.generation.cave.field;

import art.arcane.volmlib.util.noise.NoiseGenerator;
import art.arcane.volmlib.util.noise.NoiseType;

/** Shared by noise profiles and named shapes where a cave tapers into a neighbouring biome. */
public final class CaveWallRelief {
    private final NoiseGenerator noise;

    public CaveWallRelief(long seed) {
        noise = NoiseType.SIMPLEX.create(seed ^ 0x2FA2C590713B4D81L);
    }

    /** Broad overhangs and smaller ledges vary more quickly vertically than along the wall. */
    public double sample(int x, int y, int z) {
        double shape = 0.72 * noise.noiseSigned(x * 2.8, y * 6.0, z * 2.8)
                + 0.28 * noise.noiseSigned(x * 7.0, y * 16.0, z * 7.0);
        return Math.clamp(shape, -1D, 1D);
    }
}
