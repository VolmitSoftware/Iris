package art.arcane.iris.generation.datapack.density;

import art.arcane.iris.generation.datapack.noise.BlendedNoise;
import art.arcane.iris.generation.datapack.noise.EndIslands;
import art.arcane.iris.generation.datapack.noise.NormalNoise;

/** Compiled density functions: one step per node, its inputs by index. Equal parts exist once. Any number of threads may read it. */
public final class DensityProgram {
    static final int CONSTANT = 0;
    static final int NOISE = 1;
    static final int SHIFTED_NOISE = 2;
    static final int TURNED_NOISE = 3;
    static final int ISLANDS = 4;
    static final int DISTANCE = 5;
    static final int RAMP = 6;
    static final int BLENDED = 7;
    static final int UNARY = 8;
    static final int ROUND = 9;
    static final int COMBINE = 10;
    static final int ADD = 11;
    static final int SUBTRACT_FROM = 12;
    static final int MULTIPLY = 13;
    static final int DIVIDE = 14;
    static final int RAISE = 15;
    static final int LOWER = 16;
    static final int CLAMP = 17;
    static final int POWER_OF = 18;
    static final int POWER = 19;
    static final int SPLINE = 20;
    static final int LERP = 21;
    static final int CHOICE = 22;
    static final int INTERVALS = 23;
    static final int CELL = 24;
    static final int UPSCALE = 25;
    static final int NEAREST = 26;
    static final int SLICE_X = 27;
    static final int SLICE_Y = 28;
    static final int SLICE_Z = 29;
    static final int SLICE_XZ = 30;
    static final int TOP_SURFACE = 31;
    static final int MOVE = 32;
    static final int WARP_FLAT = 33;
    static final int WARP = 34;
    static final int BEARD = 35;

    final int[] codes;
    final int[] first;
    final int[] second;
    final int[] third;
    final int[] extra;
    final float[] low;
    final float[] high;
    final DensityOp[] ops;
    final Tables tables;
    final int cells;

    DensityProgram(Step[] steps, Tables tables, int cells) {
        this.tables = tables;
        this.cells = cells;
        codes = new int[steps.length];
        first = new int[steps.length];
        second = new int[steps.length];
        third = new int[steps.length];
        extra = new int[steps.length];
        low = new float[steps.length];
        high = new float[steps.length];
        ops = new DensityOp[steps.length];
        for (int i = 0; i < steps.length; i++) {
            Step step = steps[i];
            codes[i] = step.code;
            ops[i] = step.op;
            first[i] = step.first;
            second[i] = step.second;
            third[i] = step.third;
            extra[i] = step.extra;
            low[i] = step.low;
            high[i] = step.high;
        }
    }

    public int size() {
        return codes.length;
    }

    /** The value of a step that is the same everywhere, or NaN. */
    public float constant(int step) {
        return codes[step] == CONSTANT ? low[step] : Float.NaN;
    }

    record Step(int code, DensityOp op, int first, int second, int third, int extra, float low, float high) {
        static Step of(int code, int first) {
            return new Step(code, null, first, -1, -1, -1, 0F, 0F);
        }

        static Step of(int code, int first, int second, int third, int extra) {
            return new Step(code, null, first, second, third, extra, 0F, 0F);
        }

        static Step of(int code, int first, float low, float high) {
            return new Step(code, null, first, -1, -1, -1, low, high);
        }
    }

    record ScaledNoise(String id, NormalNoise noise, double scaleXz, double scaleY) {
    }

    /** What the {@link #extra} of a step points to, by its code. */
    record Tables(ScaledNoise[] noises, BlendedNoise[] blended, EndIslands islands, DensityDetail.Distance[] distances, Ramp[] ramps,
                  SplineCurve[] splines, Branches[] branches, Upscaler[] upscalers, DensityDetail.Upscale[] cellSizes) {
    }

    record Branches(float[] thresholds, int[] steps) {
        int choose(float value) {
            for (int i = 0; i < thresholds.length; i++) {
                if (value < thresholds[i]) {
                    return i;
                }
            }
            return thresholds.length;
        }
    }
}
