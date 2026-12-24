package art.arcane.iris.generation.hydrology.underground;

import art.arcane.iris.generation.hydrology.grid.CellHash;

import java.util.Arrays;

/** Smooth noise from world position alone, for edges and patches that must agree across chunks. */
final class CaveNoise {
    private static final double TURN = 2D * Math.PI;
    private static final double[] SORTED = sorted();

    private CaveNoise() {
    }

    /** Roughly -1 to 1, with features about as wide as the scale. */
    static double at(long seed, int x, int z, double scale) {
        double wide = octave(seed, x / scale, z / scale);
        double fine = octave(seed + 1L, x / scale * 2.17D, z / scale * 2.17D);
        return 1.35D * wide + 0.45D * fine;
    }

    /** A value from 0 to 1 that changes smoothly along a passage, once per wave. */
    static float along(long id, long salt, float walked, float wave) {
        int low = (int) Math.floor(walked / wave);
        float share = walked / wave - low;
        float from = (float) CellHash.unit(CellHash.mix(id, salt, low, 0));
        float to = (float) CellHash.unit(CellHash.mix(id, salt, low + 1, 0));
        return from + (to - from) * share * share * (3f - 2f * share);
    }

    /** The noise value that this share of all positions stays below. */
    static double threshold(double share) {
        if (share <= 0D) {
            return Double.NEGATIVE_INFINITY;
        }
        return share >= 1D ? Double.POSITIVE_INFINITY : SORTED[(int) (share * SORTED.length)];
    }

    private static double[] sorted() {
        double[] samples = new double[4096];
        for (int index = 0; index < samples.length; index++) {
            samples[index] = at(0L, (index & 63) * 13, (index >> 6) * 13, 5.3D);
        }
        Arrays.sort(samples);
        return samples;
    }

    private static double octave(long seed, double x, double z) {
        int cellX = (int) Math.floor(x);
        int cellZ = (int) Math.floor(z);
        double dx = x - cellX;
        double dz = z - cellZ;
        double near = blend(dx, slope(seed, cellX, cellZ, dx, dz), slope(seed, cellX + 1, cellZ, dx - 1D, dz));
        double far = blend(dx, slope(seed, cellX, cellZ + 1, dx, dz - 1D), slope(seed, cellX + 1, cellZ + 1, dx - 1D, dz - 1D));
        return blend(dz, near, far);
    }

    private static double slope(long seed, int cellX, int cellZ, double dx, double dz) {
        double angle = CellHash.unit(CellHash.mix(seed, 0x434e4f495345L, cellX, cellZ)) * TURN;
        return Math.cos(angle) * dx + Math.sin(angle) * dz;
    }

    private static double blend(double at, double from, double to) {
        return from + (to - from) * at * at * at * (at * (at * 6D - 15D) + 10D);
    }
}
