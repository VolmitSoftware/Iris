package art.arcane.iris.generation.decoration;

import art.arcane.iris.generation.hydrology.grid.CellHash;

import java.util.Arrays;

/** Scatters a decorator through the patches of its style. In all it places as much as the style has noise at or below the chance. */
public final class DecoratorPatches {
    private static final int GRID = 64;
    private static final double STEP_X = 211D;
    private static final double STEP_Z = 157D;
    private static final int LEVELS = 256;

    private final long salt;
    private final double low;
    private final double levelsPerNoise;
    private final float[] shares;

    private DecoratorPatches(long salt, double low, double levelsPerNoise, float[] shares) {
        this.salt = salt;
        this.low = low;
        this.levelsPerNoise = levelsPerNoise;
        this.shares = shares;
    }

    /** @param zoom spreads the samples so far that each one lies in another patch */
    static DecoratorPatches of(Field field, double zoom, double chance, double patchFill, long salt) {
        double[] noise = new double[GRID * GRID];
        for (int i = 0; i < noise.length; i++) {
            noise[i] = field.at((i % GRID) * STEP_X * zoom, (i / GRID) * STEP_Z * zoom);
        }
        Arrays.sort(noise);
        PatchShape shape = PatchShape.of(rank(noise, chance), patchFill);
        double low = noise[0];
        double high = noise[Math.min(noise.length - 1, (int) Math.ceil(shape.reach() * noise.length))];
        double width = Math.max(high - low, 1e-9) / (LEVELS - 1);
        float[] shares = new float[LEVELS + 1];
        double from = 0D;
        for (int level = 0; level < LEVELS; level++) {
            double to = rank(noise, low + (level + 0.5) * width);
            shares[level] = (float) shape.between(from, to);
            from = to;
        }
        shares[LEVELS] = (float) shape.edge();
        return new DecoratorPatches(salt, low, 1D / width, shares);
    }

    boolean grows(double noise, int x, int y, int z) {
        double level = (noise - low) * levelsPerNoise + 0.5;
        float share = shares[level <= 0D ? 0 : level >= LEVELS ? LEVELS : (int) level];
        return CellHash.unit(CellHash.mix(salt, y, x, z)) < share;
    }

    /** The part of all ground whose noise is at or below this value. */
    private static double rank(double[] sorted, double value) {
        int from = 0;
        int to = sorted.length;
        while (from < to) {
            int middle = (from + to) >>> 1;
            if (sorted[middle] <= value) {
                from = middle + 1;
            } else {
                to = middle;
            }
        }
        return from / (double) sorted.length;
    }

    @FunctionalInterface
    interface Field {
        double at(double x, double z);
    }
}
