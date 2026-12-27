package art.arcane.iris.pack.datapack.export.compile.decoration;

import art.arcane.iris.generation.datapack.noise.NoiseParameters;
import art.arcane.iris.generation.datapack.noise.NormalNoise;
import art.arcane.iris.generation.decoration.IrisDecorator;
import art.arcane.iris.generation.decoration.PatchShape;
import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.noise.CNG;

import java.util.Arrays;
import java.util.List;

final class DecoratorCoverage {
    static final int PATTERN_OCTAVE = 0;
    static final List<Double> PATTERN_AMPLITUDES = List.of(1.0);
    private static final long STYLE_SEED = 0x0DEC_0A7EL;
    private static final String PATTERN_NOISE = "iris_export:decorator_pattern";
    private static final int GRID = 128;
    private static final double STEP_X = 211.0;
    private static final double STEP_Z = 157.0;
    private static final int[] LAGS = {1, 2, 4, 8, 16, 32, 64, 128};
    private static final double HALF_EXCESS = 0.5;
    private static final double MIN_PATCH = 2.0;
    private static final int MIN_HITS = 64;
    private static final double VANILLA_SCALE = 1.0 / 64.0;
    private static final double VANILLA_Y = 64.0;
    private static final double MAX_THRESHOLD = 1.0;

    private DecoratorCoverage() {
    }

    static Coverage measure(IrisDecorator decorator, double chance, IrisData data) {
        IrisGeneratorStyle style = decorator.getStyle();
        CNG generator = style.createNoCache(new RNG(STYLE_SEED), data.standalonePackRuntime());
        double zoom = style.getZoom();
        double[] noise = sorted((x, z) -> generator.fitDouble(0.0, 1.0, x / zoom, z / zoom));
        double share = 0.0;
        for (double value : noise) {
            share += value <= chance ? 1.0 / noise.length : 0.0;
        }
        if (!decorator.formsPatches()) {
            return new Coverage(share, patch((x, z) -> generator.fitDouble(0.0, 1.0, x / zoom, z / zoom) <= chance), share, 1.0, 0.0);
        }
        PatchShape shape = PatchShape.of(share, decorator.getPatchFill());
        double ground = shape.reach() < 1.0 ? shape.reach() : 0.5;
        double edge = quantile(noise, ground);
        return new Coverage(share, patch((x, z) -> generator.fitDouble(0.0, 1.0, x / zoom, z / zoom) <= edge),
                ground, shape.between(0.0, ground), shape.between(ground, 1.0));
    }

    static Pattern pattern(Coverage coverage) {
        NormalNoise noise = NormalNoise.forWorld(PATTERN_NOISE, NoiseParameters.plain(PATTERN_OCTAVE, PATTERN_AMPLITUDES), 0L);
        Noise field = (x, z) -> noise.get(x * VANILLA_SCALE, VANILLA_Y * VANILLA_SCALE, z * VANILLA_SCALE);
        double threshold = Math.clamp(quantile(sorted(field), coverage.ground()), -MAX_THRESHOLD, MAX_THRESHOLD);
        return new Pattern(threshold, VANILLA_SCALE * patch((x, z) -> field.at(x, z) < threshold) / coverage.patch());
    }

    private static double[] sorted(Noise noise) {
        double[] sorted = new double[GRID * GRID];
        for (int index = 0; index < sorted.length; index++) {
            sorted[index] = noise.at(index / GRID * STEP_X, index % GRID * STEP_Z);
        }
        Arrays.sort(sorted);
        return sorted;
    }

    private static double quantile(double[] sorted, double rank) {
        double position = rank * (sorted.length - 1);
        int lower = (int) Math.floor(position);
        int upper = Math.min(sorted.length - 1, lower + 1);
        return sorted[lower] + (sorted[upper] - sorted[lower]) * (position - lower);
    }

    /** Half the width of a patch, or 0 if the gate has none. */
    private static double patch(Gate gate) {
        int hits = 0;
        int[] both = new int[LAGS.length];
        for (int i = 0; i < GRID; i++) {
            for (int j = 0; j < GRID; j++) {
                double x = i * STEP_X;
                double z = j * STEP_Z;
                if (!gate.passes(x, z)) {
                    continue;
                }
                hits++;
                for (int lag = 0; lag < LAGS.length; lag++) {
                    both[lag] += gate.passes(x + LAGS[lag], z) ? 1 : 0;
                    both[lag] += gate.passes(x, z + LAGS[lag]) ? 1 : 0;
                }
            }
        }
        double share = (double) hits / (GRID * GRID);
        return hits < MIN_HITS || share >= 1.0 ? 0.0 : patch(both, hits, share);
    }

    private static double patch(int[] both, int hits, double share) {
        double previousLag = 0.0;
        double previousExcess = 1.0;
        for (int lag = 0; lag < LAGS.length; lag++) {
            double excess = ((double) both[lag] / (2.0 * hits) - share) / (1.0 - share);
            if (excess < HALF_EXCESS) {
                double fraction = (previousExcess - HALF_EXCESS) / (previousExcess - excess);
                if (previousLag == 0.0) {
                    return LAGS[lag] * fraction;
                }
                double low = Math.log(previousLag);
                return Math.exp(low + (Math.log(LAGS[lag]) - low) * fraction);
            }
            previousLag = LAGS[lag];
            previousExcess = excess;
        }
        return LAGS[LAGS.length - 1];
    }

    /**
     * @param share  the plants on all ground
     * @param patch  the size of a patch
     * @param ground the ground that patches take
     * @param fill   the plants on that ground
     * @param loners the plants on the ground between
     */
    record Coverage(double share, double patch, double ground, double fill, double loners) {
        static Coverage even(double share) {
            return new Coverage(share, 0.0, 1.0, share, share);
        }

        boolean patterned() {
            return share > 0.0 && share < 1.0 && patch >= MIN_PATCH;
        }
    }

    record Pattern(double threshold, double scale) {
    }

    @FunctionalInterface
    private interface Gate {
        boolean passes(double x, double z);
    }

    @FunctionalInterface
    private interface Noise {
        double at(double x, double z);
    }
}
