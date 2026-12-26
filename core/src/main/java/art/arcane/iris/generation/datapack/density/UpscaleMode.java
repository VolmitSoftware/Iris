package art.arcane.iris.generation.datapack.density;

import art.arcane.iris.generation.datapack.noise.GameMath;
import art.arcane.iris.generation.datapack.noise.Interval;

import java.util.ArrayList;
import java.util.List;

/** How values between the corners of cells come about. */
public enum UpscaleMode {
    NEAREST_NEIGHBOR(0, 0, true),
    INTERPOLATE_LINEAR(0, 1, true),
    INTERPOLATE_COSINE(0, 1, true),
    INTERPOLATE_CUBIC(1, 2, true),
    B_SPLINE_CUBIC(1, 2, false);

    final int before;
    final int after;
    /** Whether a corner keeps the value that was sampled there. */
    final boolean exact;

    UpscaleMode(int before, int after, boolean exact) {
        this.before = before;
        this.after = after;
        this.exact = exact;
    }

    int samples() {
        return before + 1 + after;
    }

    /** The weights of the samples for each block of a cell. */
    float[][] weights(int cellSize) {
        float[][] weights = new float[cellSize][];
        for (int i = 0; i < cellSize; i++) {
            weights[i] = weights((float) i / cellSize);
        }
        return weights;
    }

    private float[] weights(float alpha) {
        float square = alpha * alpha;
        float cube = alpha * alpha * alpha;
        return switch (this) {
            case NEAREST_NEIGHBOR -> new float[]{1F};
            case INTERPOLATE_LINEAR -> new float[]{1F - alpha, alpha};
            case INTERPOLATE_COSINE -> {
                float eased = -(GameMath.cos((float) Math.PI * alpha) - 1F) / 2F;
                yield new float[]{1F - eased, eased};
            }
            case INTERPOLATE_CUBIC -> new float[]{
                    -0.5F * cube + square - 0.5F * alpha,
                    1.5F * cube - 2.5F * square + 1F,
                    -1.5F * cube + 2F * square + 0.5F * alpha,
                    0.5F * cube - 0.5F * square};
            case B_SPLINE_CUBIC -> {
                float rest = 1F - alpha;
                yield new float[]{
                        rest * rest * rest / 6F,
                        (3F * cube - 6F * square + 4F) / 6F,
                        (-3F * cube + 3F * square + 3F * alpha + 1F) / 6F,
                        cube / 6F};
            }
        };
    }

    Interval range(Interval input, int cellSize) {
        List<Interval> ranges = new ArrayList<>();
        for (float[] weights : weights(cellSize)) {
            Interval sum = Interval.exact(0F);
            for (float weight : weights) {
                sum = Interval.add(sum, Interval.mul(Interval.exact(weight), input));
            }
            ranges.add(sum);
        }
        return Interval.around(ranges);
    }
}
