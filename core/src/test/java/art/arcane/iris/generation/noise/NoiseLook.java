package art.arcane.iris.generation.noise;

import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.noise.CNG;

import java.util.Arrays;

/** What a noise looks like in 2D, whatever its seed and its size are. */
record NoiseLook(double[] traits) {
    private static final int PICTURES = 12;
    private static final int EDGE = 160;
    private static final double SAMPLES_PER_FEATURE = 10D;
    private static final int SIZE_PROBES = 3000;
    private static final int SIZE_STEPS = 28;
    private static final double[] HEIGHT_PARTS = {0.05D, 0.15D, 0.25D, 0.35D, 0.45D, 0.55D, 0.65D, 0.75D, 0.85D, 0.95D};
    private static final double[] SLOPE_PARTS = {0.1D, 0.3D, 0.5D, 0.7D, 0.9D, 0.98D};
    private static final double[] CURVE_PARTS = {0.02D, 0.1D, 0.3D, 0.7D, 0.9D, 0.98D};
    private static final int[] DIRECTION_WINDOWS = {8, 24};
    private static final int[] BEND_WINDOWS = {6, 12};
    private static final int DETAIL_LEVELS = 5;

    static NoiseLook of(IrisGeneratorStyle style) {
        CNG[] generators = new CNG[PICTURES];
        for (int picture = 0; picture < PICTURES; picture++) {
            generators[picture] = style.createNoCache(new RNG(picture * 7919L + 11L), PackRuntime.standalone(null));
        }
        double step = featureSize(generators) / SAMPLES_PER_FEATURE;
        double[] mean = null;
        for (int picture = 0; picture < PICTURES; picture++) {
            double[] traits = describe(picture(generators[picture], picture, step));
            if (mean == null) {
                mean = new double[traits.length];
            }
            for (int index = 0; index < traits.length; index++) {
                mean[index] += traits[index] / PICTURES;
            }
        }
        return new NoiseLook(mean);
    }

    double distance(NoiseLook other) {
        double sum = 0D;
        for (int index = 0; index < traits.length; index++) {
            sum += Math.abs(traits[index] - other.traits[index]);
        }
        return sum;
    }

    private static double[][] picture(CNG generator, int picture, double step) {
        double left = picture * 7331.37D - 40000D;
        double top = picture * -5113.91D + 30000D;
        double[][] heights = new double[EDGE][EDGE];
        for (int z = 0; z < EDGE; z++) {
            for (int x = 0; x < EDGE; x++) {
                heights[z][x] = generator.noise(left + x * step, top + z * step);
            }
        }
        return heights;
    }

    /** The distance in blocks over which the noise loses half of its likeness to itself. */
    private static double featureSize(CNG[] generators) {
        double[] difference = new double[SIZE_STEPS];
        double sum = 0D;
        double squares = 0D;
        for (int index = 0; index < SIZE_PROBES; index++) {
            CNG generator = generators[index % generators.length];
            double x = (index * 0.7548776662466927D % 1D - 0.5D) * 60000D;
            double z = (index * 0.5698402909980532D % 1D - 0.5D) * 60000D;
            double angle = index * 2.399963229728653D;
            double height = generator.noise(x, z);
            sum += height;
            squares += height * height;
            for (int step = 0; step < SIZE_STEPS; step++) {
                double distance = sizeStep(step);
                double other = generator.noise(x + Math.cos(angle) * distance, z + Math.sin(angle) * distance);
                difference[step] += (height - other) * (height - other);
            }
        }
        double mean = sum / SIZE_PROBES;
        double variance = squares / SIZE_PROBES - mean * mean;
        if (variance < 1E-9D) {
            return 1D;
        }
        double before = 0D;
        for (int step = 0; step < SIZE_STEPS; step++) {
            double lost = difference[step] / SIZE_PROBES * 0.5D / variance;
            if (lost >= 0.5D) {
                double from = step == 0 ? 0D : sizeStep(step - 1);
                return from + (sizeStep(step) - from) * (0.5D - before) / (lost - before);
            }
            before = lost;
        }
        return sizeStep(SIZE_STEPS - 1);
    }

    private static double sizeStep(int step) {
        return Math.pow(2D, step * 0.5D - 3D);
    }

    private static double[] describe(double[][] heights) {
        double[] sorted = Arrays.stream(heights).flatMapToDouble(Arrays::stream).sorted().toArray();
        double mean = Arrays.stream(sorted).average().orElseThrow();
        double variance = Math.max(Arrays.stream(sorted).map(height -> (height - mean) * (height - mean)).average().orElseThrow(), 1E-12D);
        double unit = SAMPLES_PER_FEATURE / Math.sqrt(variance);
        int inner = EDGE - 2;
        double[] slopes = new double[inner * inner];
        double[] curves = new double[inner * inner];
        double[][] along = new double[EDGE - 1][EDGE - 1];
        double[][] across = new double[EDGE - 1][EDGE - 1];
        for (int z = 0; z < EDGE - 1; z++) {
            for (int x = 0; x < EDGE - 1; x++) {
                along[z][x] = (heights[z][x + 1] - heights[z][x]) * unit;
                across[z][x] = (heights[z + 1][x] - heights[z][x]) * unit;
            }
        }
        for (int z = 1; z <= inner; z++) {
            for (int x = 1; x <= inner; x++) {
                int index = (z - 1) * inner + x - 1;
                slopes[index] = Math.hypot(along[z][x], across[z][x]);
                curves[index] = along[z][x] - along[z][x - 1] + across[z][x] - across[z - 1][x];
            }
        }
        Arrays.sort(slopes);
        Arrays.sort(curves);

        double[] traits = new double[HEIGHT_PARTS.length + SLOPE_PARTS.length + CURVE_PARTS.length
                + DIRECTION_WINDOWS.length + BEND_WINDOWS.length + DETAIL_LEVELS];
        int at = 0;
        for (double part : HEIGHT_PARTS) {
            traits[at++] = 0.3D * at(sorted, part);
        }
        for (double part : SLOPE_PARTS) {
            traits[at++] = 0.17D * Math.log1p(2D * at(slopes, part));
        }
        for (double part : CURVE_PARTS) {
            double curve = at(curves, part);
            traits[at++] = 0.12D * Math.signum(curve) * Math.log1p(2D * Math.abs(curve));
        }
        for (int window : DIRECTION_WINDOWS) {
            traits[at++] = 0.8D * direction(along, across, window);
        }
        for (int window : BEND_WINDOWS) {
            traits[at++] = 0.9D * straightness(along, across, window);
        }
        double[][] coarser = heights;
        for (int level = 0; level < DETAIL_LEVELS; level++) {
            double[][] half = halved(coarser);
            traits[at++] = 0.4D * Math.sqrt(Math.max(0D, meanSquare(coarser) - meanSquare(half)) / variance);
            coarser = half;
        }
        return traits;
    }

    private static double at(double[] sorted, double part) {
        return sorted[(int) (part * sorted.length)];
    }

    /** How much the slopes inside a window share one direction: 0 for none, 1 for all. */
    private static double direction(double[][] along, double[][] across, int window) {
        double shared = 0D;
        double all = 0D;
        for (int top = 0; top + window < EDGE; top += window) {
            for (int left = 0; left + window < EDGE; left += window) {
                Tensor tensor = Tensor.of(along, across, left, top, window);
                shared += tensor.length();
                all += tensor.energy();
            }
        }
        return all == 0D ? 0D : shared / all;
    }

    /** How well the direction of an edge holds from one window to the next. */
    private static double straightness(double[][] along, double[][] across, int window) {
        int windows = (EDGE - 1) / window;
        Tensor[][] tensors = new Tensor[windows][windows];
        for (int row = 0; row < windows; row++) {
            for (int column = 0; column < windows; column++) {
                tensors[row][column] = Tensor.of(along, across, column * window, row * window, window);
            }
        }
        double held = 0D;
        double all = 0D;
        for (int row = 0; row < windows; row++) {
            for (int column = 0; column < windows; column++) {
                Tensor[] next = {column + 1 < windows ? tensors[row][column + 1] : null, row + 1 < windows ? tensors[row + 1][column] : null};
                for (Tensor neighbour : next) {
                    double strength = neighbour == null ? 0D : Math.sqrt(tensors[row][column].length() * neighbour.length());
                    if (strength > 1E-12D) {
                        held += tensors[row][column].dot(neighbour) / strength;
                        all += strength;
                    }
                }
            }
        }
        return all == 0D ? 0D : held / all;
    }

    private static double[][] halved(double[][] heights) {
        int edge = heights.length / 2;
        double[][] half = new double[edge][edge];
        for (int z = 0; z < edge; z++) {
            for (int x = 0; x < edge; x++) {
                half[z][x] = (heights[2 * z][2 * x] + heights[2 * z][2 * x + 1]
                        + heights[2 * z + 1][2 * x] + heights[2 * z + 1][2 * x + 1]) * 0.25D;
            }
        }
        return half;
    }

    private static double meanSquare(double[][] heights) {
        return Arrays.stream(heights).flatMapToDouble(Arrays::stream).map(height -> height * height).average().orElseThrow();
    }

    /** The slopes of one window, with opposite directions counted as the same. */
    private record Tensor(double straight, double diagonal, double energy) {
        private static Tensor of(double[][] along, double[][] across, int left, int top, int window) {
            double xx = 0D;
            double zz = 0D;
            double xz = 0D;
            for (int z = top; z < top + window; z++) {
                for (int x = left; x < left + window; x++) {
                    xx += along[z][x] * along[z][x];
                    zz += across[z][x] * across[z][x];
                    xz += along[z][x] * across[z][x];
                }
            }
            return new Tensor(xx - zz, 2D * xz, xx + zz);
        }

        private double length() {
            return Math.hypot(straight, diagonal);
        }

        private double dot(Tensor other) {
            return straight * other.straight + diagonal * other.diagonal;
        }
    }
}
