package art.arcane.iris.generation.datapack.density;

import art.arcane.iris.generation.datapack.noise.GameMath;

/** The arithmetic of density functions, for one value and for the first {@code size} values of an array. */
final class DensityMath {
    private DensityMath() {
    }

    static float softened(float value, float factor) {
        return value > 0F ? value : value * factor;
    }

    static float squeezed(float value) {
        float clamped = Math.clamp(value, -1F, 1F);
        return clamped / 2F - clamped * clamped * clamped / 24F;
    }

    static float rounded(DensityOp op, float value) {
        return switch (op) {
            case FLOOR -> (float) Math.floor(value);
            case ROUND -> Math.round(value);
            case CEIL -> (float) Math.ceil(value);
            default -> value > 0F ? (float) Math.floor(value) : (float) Math.ceil(value);
        };
    }

    static float rounded(DensityOp op, float value, float multiple) {
        return multiple == 0F ? value : rounded(op, value / multiple) * multiple;
    }

    static float blended(float alpha, float first, float second) {
        return alpha == 0F ? first : alpha == 1F ? second : GameMath.lerp(alpha, first, second);
    }

    static void unary(DensityOp op, float[] values, int size) {
        switch (op) {
            case ABS -> {
                for (int i = 0; i < size; i++) {
                    values[i] = Math.abs(values[i]);
                }
            }
            case SQUARE -> {
                for (int i = 0; i < size; i++) {
                    values[i] = values[i] * values[i];
                }
            }
            case CUBE -> {
                for (int i = 0; i < size; i++) {
                    values[i] = values[i] * values[i] * values[i];
                }
            }
            case HALF_NEGATIVE -> soften(values, size, 0.5F);
            case QUARTER_NEGATIVE -> soften(values, size, 0.25F);
            case SQUEEZE -> {
                for (int i = 0; i < size; i++) {
                    values[i] = squeezed(values[i]);
                }
            }
            case NEGATE -> {
                for (int i = 0; i < size; i++) {
                    values[i] = -values[i];
                }
            }
            default -> {
                for (int i = 0; i < size; i++) {
                    values[i] = unary(op, values[i]);
                }
            }
        }
    }

    static float unary(DensityOp op, float value) {
        return switch (op) {
            case ABS -> Math.abs(value);
            case SQUARE -> value * value;
            case CUBE -> value * value * value;
            case SQRT -> (float) Math.sqrt(value);
            case HALF_NEGATIVE -> softened(value, 0.5F);
            case QUARTER_NEGATIVE -> softened(value, 0.25F);
            case RECIPROCAL -> 1F / value;
            case NEGATE -> -value;
            case SQUEEZE -> squeezed(value);
            case LOG -> (float) Math.log(value);
            case SIGN -> Math.signum(value);
            default -> throw new IllegalStateException("Not a function of one value: " + op);
        };
    }

    private static void soften(float[] values, int size, float factor) {
        for (int i = 0; i < size; i++) {
            float value = values[i];
            values[i] = value > 0F ? value : value * factor;
        }
    }

    static void add(float[] values, float constant, int size) {
        for (int i = 0; i < size; i++) {
            values[i] += constant;
        }
    }

    static void subtractFrom(float constant, float[] values, int size) {
        for (int i = 0; i < size; i++) {
            values[i] = constant - values[i];
        }
    }

    static void multiply(float[] values, float constant, int size) {
        for (int i = 0; i < size; i++) {
            values[i] *= constant;
        }
    }

    static void divide(float constant, float[] values, int size) {
        for (int i = 0; i < size; i++) {
            values[i] = constant / values[i];
        }
    }

    // Unlike Math.max and Math.min, the comparisons keep NaN, as the game does for whole volumes.
    static void raise(float[] values, float floor, int size) {
        for (int i = 0; i < size; i++) {
            float value = values[i];
            values[i] = floor > value ? floor : value;
        }
    }

    static void lower(float[] values, float ceiling, int size) {
        for (int i = 0; i < size; i++) {
            float value = values[i];
            values[i] = ceiling < value ? ceiling : value;
        }
    }

    static void clamp(float[] values, float min, float max, int size) {
        for (int i = 0; i < size; i++) {
            values[i] = Math.clamp(values[i], min, max);
        }
    }

    static void combine(DensityOp op, float[] left, float[] right, int size) {
        switch (op) {
            case ADD -> {
                for (int i = 0; i < size; i++) {
                    left[i] += right[i];
                }
            }
            case SUB -> {
                for (int i = 0; i < size; i++) {
                    left[i] -= right[i];
                }
            }
            case MUL -> {
                for (int i = 0; i < size; i++) {
                    left[i] *= right[i];
                }
            }
            case DIV -> {
                for (int i = 0; i < size; i++) {
                    left[i] /= right[i];
                }
            }
            case MIN -> {
                for (int i = 0; i < size; i++) {
                    left[i] = right[i] < left[i] ? right[i] : left[i];
                }
            }
            case MAX -> {
                for (int i = 0; i < size; i++) {
                    left[i] = right[i] > left[i] ? right[i] : left[i];
                }
            }
            case POW -> {
                for (int i = 0; i < size; i++) {
                    left[i] = (float) Math.pow(left[i], right[i]);
                }
            }
            default -> {
                for (int i = 0; i < size; i++) {
                    left[i] = rounded(op, left[i], right[i]);
                }
            }
        }
    }

    static float distance(DensityDetail.Metric metric, float x, float y, float z) {
        return switch (metric) {
            case EUCLIDEAN -> (float) Math.sqrt(x * x + y * y + z * z);
            case EUCLIDEAN_SQUARED -> x * x + y * y + z * z;
            case MANHATTAN -> Math.abs(x) + Math.abs(y) + Math.abs(z);
            case CHEBYSHEV -> Math.max(Math.max(Math.abs(x), Math.abs(y)), Math.abs(z));
        };
    }
}
