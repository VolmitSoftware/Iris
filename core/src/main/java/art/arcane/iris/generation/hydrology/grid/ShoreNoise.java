package art.arcane.iris.generation.hydrology.grid;

import art.arcane.volmlib.util.noise.FastNoiseDouble;
import art.arcane.volmlib.util.noise.NoiseGenerator;
import art.arcane.volmlib.util.noise.NoiseType;
import art.arcane.volmlib.util.noise.OffsetNoiseGenerator;
import art.arcane.volmlib.util.noise.SimplexNoise;

/** The same two scales of simplex noise for a whole pond survey and for individual spill checks. */
public final class ShoreNoise {
    private static final double SIMPLEX_FEATURE_SIZE = 100D;
    private static final double SHORE_WAVELENGTH = 16D;
    static final double SCALE = SIMPLEX_FEATURE_SIZE / SHORE_WAVELENGTH;

    private final NoiseGenerator shore;
    private final float roundness;
    final Parameters parameters;

    public ShoreNoise(long seed, float roundness) {
        this.shore = NoiseType.SIMPLEX.create(seed);
        this.roundness = roundness;
        if (shore instanceof OffsetNoiseGenerator offset && offset.getBase() instanceof SimplexNoise simplex
                && simplex.getOctaves() == 1) {
            FastNoiseDouble noise = simplex.getFastNoise();
            parameters = new Parameters(noise.getSeed(), noise.getFrequency(), offset.getOffsetX(), offset.getOffsetZ(), roundness);
        } else {
            parameters = null;
        }
    }

    public float at(int x, int z) {
        double signed = 0.7D * shore.noiseSigned(x * SCALE, z * SCALE)
                + 0.3D * shore.noiseSigned(x * SCALE / 3D, z * SCALE / 3D);
        return (float) (roundness * 0.5D * (1D + Math.clamp(signed, -1D, 1D)));
    }

    public float[] survey(int originX, int originZ, int width, int depth, int step) {
        float[] lift = new float[Math.multiplyExact(width, depth)];
        if (roundness > 0f && !GridCompute.survey(parameters, originX, originZ, width, step, lift)) {
            int index = 0;
            for (int row = 0; row < depth; row++) {
                for (int col = 0; col < width; col++) {
                    lift[index++] = at(originX + col * step, originZ + row * step);
                }
            }
        }
        return lift;
    }

    record Parameters(long seed, double frequency, double offsetX, double offsetZ, float roundness) {
    }
}
