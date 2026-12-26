package art.arcane.iris.generation.datapack.noise;

import java.util.List;

/**
 * The values that a function can reach. The game leaves out work and chooses between formulas by these bounds,
 * so they have to come out the same to the last bit.
 */
public final class Interval {
    /** No value but NaN, or nothing known. */
    public static final Interval NONE = new Interval(Float.NaN, Float.NaN);
    public static final Interval INFINITE = new Interval(Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY);

    private final float min;
    private final float max;

    private Interval(float min, float max) {
        this.min = min;
        this.max = max;
    }

    public static Interval of(float min, float max) {
        if (Float.isNaN(min) || Float.isNaN(max) || max < min) {
            throw new IllegalArgumentException("No interval from " + min + " to " + max);
        }
        return new Interval(min, max);
    }

    public static Interval exact(float value) {
        return of(value, value);
    }

    public static Interval symmetric(float bound) {
        return of(-bound, bound);
    }

    public static Interval around(List<Interval> parts) {
        float min = Float.POSITIVE_INFINITY;
        float max = Float.NEGATIVE_INFINITY;
        for (Interval part : parts) {
            if (!part.isNone()) {
                min = Math.min(part.min, min);
                max = Math.max(part.max, max);
            }
        }
        return max < min ? NONE : of(min, max);
    }

    public static Interval between(float first, float second) {
        if (Float.isNaN(first)) {
            return Float.isNaN(second) ? NONE : exact(second);
        }
        return Float.isNaN(second) ? exact(first) : of(Math.min(first, second), Math.max(first, second));
    }

    private static Interval around(Interval part, float value) {
        if (Float.isNaN(value)) {
            return part;
        }
        return part.isNone() ? exact(value) : of(Math.min(part.min, value), Math.max(part.max, value));
    }

    private static Interval orNone(float min, float max) {
        return Float.isNaN(min) || Float.isNaN(max) ? NONE : of(min, max);
    }

    public float min() {
        return min;
    }

    public float max() {
        return max;
    }

    public boolean isNone() {
        return this == NONE;
    }

    private boolean contains(float value) {
        return value >= min && value <= max;
    }

    public static Interval add(Interval left, Interval right) {
        return orNone(left.min + right.min, left.max + right.max);
    }

    public static Interval sub(Interval left, Interval right) {
        return orNone(left.min - right.max, left.max - right.min);
    }

    public static Interval mul(Interval left, Interval right) {
        if (left.isNone() || right.isNone()) {
            return NONE;
        }
        float a = product(left.min, right.min);
        float b = product(left.min, right.max);
        float c = product(left.max, right.min);
        float d = product(left.max, right.max);
        return of(Math.min(Math.min(a, b), Math.min(c, d)), Math.max(Math.max(a, b), Math.max(c, d)));
    }

    private static float product(float left, float right) {
        return left != 0F && right != 0F ? left * right : 0F;
    }

    public static Interval reciprocal(Interval input) {
        if (input.isNone() || input.min == 0F && input.max == 0F) {
            return NONE;
        }
        if (!input.contains(0F)) {
            return of(1F / input.max, 1F / input.min);
        }
        if (input.max == 0F) {
            return of(Float.NEGATIVE_INFINITY, 1F / input.min);
        }
        return input.min == 0F ? of(1F / input.max, Float.POSITIVE_INFINITY) : INFINITE;
    }

    public static Interval div(Interval left, Interval right) {
        return mul(left, reciprocal(right));
    }

    public static Interval min(Interval left, Interval right) {
        return left.isNone() || right.isNone() ? NONE : of(Math.min(left.min, right.min), Math.min(left.max, right.max));
    }

    public static Interval max(Interval left, Interval right) {
        return left.isNone() || right.isNone() ? NONE : of(Math.max(left.min, right.min), Math.max(left.max, right.max));
    }

    public static Interval clamp(Interval input, float min, float max) {
        if (input.isNone()) {
            return NONE;
        }
        if (input.min >= max) {
            return exact(max);
        }
        return input.max <= min ? exact(min) : of(Math.max(input.min, min), Math.min(input.max, max));
    }

    public static Interval abs(Interval input) {
        return input.isNone() ? NONE : fold(input, Math.abs(input.min), Math.abs(input.max));
    }

    public static Interval square(Interval input) {
        return input.isNone() ? NONE : fold(input, input.min * input.min, input.max * input.max);
    }

    private static Interval fold(Interval input, float atMin, float atMax) {
        return of(input.contains(0F) ? 0F : Math.min(atMin, atMax), Math.max(atMin, atMax));
    }

    public static Interval sign(Interval input) {
        if (input.isNone()) {
            return NONE;
        }
        if (input.min == input.max) {
            return exact(Math.signum(input.min));
        }
        if (!input.contains(0F)) {
            return exact(input.min > 0F ? 1F : -1F);
        }
        return of(input.min == 0F ? 0F : -1F, input.max == 0F ? 0F : 1F);
    }

    public static Interval log(Interval input) {
        if (input.max < 0F) {
            return NONE;
        }
        return rising(max(input, exact(0F)), value -> (float) Math.log(value));
    }

    /** For functions that only rise or only fall. */
    public static Interval rising(Interval input, Curve curve) {
        if (input.isNone()) {
            return NONE;
        }
        float atMin = curve.at(input.min);
        float atMax = curve.at(input.max);
        return of(Math.min(atMin, atMax), Math.max(atMin, atMax));
    }

    public static Interval lerp(Interval alpha, Interval first, Interval second) {
        if (alpha.isNone() || first.isNone() || second.isNone()) {
            return NONE;
        }
        return around(List.of(lerp(alpha, first.min, second.min), lerp(alpha, first.max, second.min),
                lerp(alpha, first.min, second.max), lerp(alpha, first.max, second.max)));
    }

    private static Interval lerp(Interval alpha, float first, float second) {
        if (Float.isFinite(first) && Float.isFinite(second)) {
            return between(first + product(alpha.min, second - first), first + product(alpha.max, second - first));
        }
        if (first == second) {
            return exact(first);
        }
        float atMin = infiniteLerp(alpha.min, first, second);
        float atMax = infiniteLerp(alpha.max, first, second);
        return Float.isNaN(atMin) || Float.isNaN(atMax) ? NONE : between(atMin, atMax);
    }

    private static float infiniteLerp(float alpha, float first, float second) {
        float firstPart = product(1F - alpha, first);
        float secondPart = product(alpha, second);
        if (!Float.isInfinite(firstPart) || !Float.isInfinite(secondPart)) {
            return firstPart + secondPart;
        }
        if (alpha > 0F && alpha < 1F) {
            return Float.NaN;
        }
        return (second > first) == (alpha <= 0F) ? Float.NEGATIVE_INFINITY : Float.POSITIVE_INFINITY;
    }

    public static Interval pow(Interval base, Interval exponent) {
        if (base.isNone() || exponent.isNone()) {
            return NONE;
        }
        if (base.min == base.max) {
            return pow(base.min, exponent);
        }
        Interval result = around(List.of(pow(base.min, exponent), pow(base.max, exponent)));
        if (base.contains(0F)) {
            if (base.max > 0F) {
                result = around(List.of(result, pow(0F, exponent)));
            }
            if (base.min < 0F) {
                result = around(List.of(result, pow(-0F, exponent)));
            }
        }
        return result;
    }

    private static Interval pow(float base, Interval exponent) {
        if (exponent.min == exponent.max) {
            float value = power(base, exponent.min);
            return Float.isNaN(value) ? NONE : exact(value);
        }
        if (base == 0F) {
            return mul(zeroToThe(exponent), exact(Math.copySign(1F, base)));
        }
        if (base == 1F) {
            return exact(1F);
        }
        if (base < 0F) {
            return negativeToThe(base, exponent);
        }
        boolean endless = Float.isInfinite(exponent.min);
        if (endless && Float.isInfinite(exponent.max)) {
            return of(0F, Float.POSITIVE_INFINITY);
        }
        if (endless) {
            return base < 1F ? of(power(base, exponent.max), Float.POSITIVE_INFINITY) : of(0F, power(base, exponent.max));
        }
        if (Float.isInfinite(exponent.max)) {
            return base < 1F ? of(0F, power(base, exponent.min)) : of(power(base, exponent.min), Float.POSITIVE_INFINITY);
        }
        return between(power(base, exponent.min), power(base, exponent.max));
    }

    private static Interval zeroToThe(Interval exponent) {
        if (!exponent.contains(0F)) {
            return exact(exponent.max < 0F ? Float.POSITIVE_INFINITY : 0F);
        }
        if (exponent.max == 0F) {
            return of(1F, Float.POSITIVE_INFINITY);
        }
        return of(0F, exponent.min == 0F ? 1F : Float.POSITIVE_INFINITY);
    }

    private static Interval negativeToThe(float base, Interval exponent) {
        float lowest = (float) Math.ceil(exponent.min);
        float highest = (float) Math.floor(exponent.max);
        if (highest < lowest) {
            return NONE;
        }
        float atLowest = power(base, lowest);
        float atHighest = power(base, highest);
        Interval result = between(atLowest, atHighest);
        if (Float.isInfinite(lowest)) {
            result = around(result, -atLowest);
        } else if (lowest + 1F < highest) {
            result = around(result, power(base, lowest + 1F));
        }
        if (Float.isInfinite(highest)) {
            result = around(result, -atHighest);
        } else if (highest - 1F > lowest) {
            result = around(result, power(base, highest - 1F));
        }
        return result;
    }

    private static float power(float base, float exponent) {
        return (float) Math.pow(base, exponent);
    }

    @Override
    public String toString() {
        return isNone() ? "none" : "[" + min + "; " + max + "]";
    }

    @FunctionalInterface
    public interface Curve {
        float at(float value);
    }
}
