package art.arcane.iris.generation.runtime;

import art.arcane.volmlib.util.interpolation.NoiseBounds;

/**
 * Lowest and highest height of every generator that reaches one place. Generators are indices into
 * {@link TerrainGenerators}, in ascending order; one that is missing adds nothing.
 */
final class GeneratorBounds {
    static final int END = Integer.MAX_VALUE;
    static final NoiseBounds FLAT = new NoiseBounds(0D, 0D);
    static final GeneratorBounds NONE = new GeneratorBounds(new int[0], new NoiseBounds[0]);

    private final int[] generators;
    private final NoiseBounds[] bounds;

    GeneratorBounds(int[] generators, NoiseBounds[] bounds) {
        this.generators = generators;
        this.bounds = bounds;
    }

    int size() {
        return generators.length;
    }

    /** The generator at a position, or {@link #END} past the last one. */
    int generator(int position) {
        return position < generators.length ? generators[position] : END;
    }

    NoiseBounds bounds(int position) {
        return bounds[position];
    }

    NoiseBounds of(int generator) {
        for (int position = 0; position < generators.length; position++) {
            if (generators[position] == generator) {
                return bounds[position];
            }
        }
        return FLAT;
    }

    boolean finite() {
        for (NoiseBounds bound : bounds) {
            if (!Double.isFinite(bound.min()) || !Double.isFinite(bound.max())) {
                return false;
            }
        }
        return true;
    }

    boolean matches(int[] otherGenerators, NoiseBounds[] otherBounds, int size) {
        if (size != generators.length) {
            return false;
        }
        for (int position = 0; position < size; position++) {
            if (generators[position] != otherGenerators[position] || !same(bounds[position], otherBounds[position])) {
                return false;
            }
        }
        return true;
    }

    boolean sameAs(GeneratorBounds other) {
        return matches(other.generators, other.bounds, other.generators.length);
    }

    static boolean same(NoiseBounds first, NoiseBounds second) {
        return first == second || Double.doubleToRawLongBits(first.min()) == Double.doubleToRawLongBits(second.min())
                && Double.doubleToRawLongBits(first.max()) == Double.doubleToRawLongBits(second.max());
    }
}
