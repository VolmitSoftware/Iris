package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.noise.IrisInterpolator;
import art.arcane.volmlib.util.interpolation.InterpolationMethod;
import art.arcane.volmlib.util.interpolation.NoiseBounds;
import art.arcane.volmlib.util.interpolation.NoiseBoundsProvider;
import art.arcane.volmlib.util.interpolation.RoundSamples;

import java.util.Arrays;

/**
 * Blends the ranges of the biomes around a place. Each biome is looked up once per group: the first pass of the
 * interpolator records which ranges it met, and every generator whose range varies replays that record. A round
 * blend needs no replay: it adds up the weight of each range it met.
 * Not safe for nested use.
 */
final class BoundsBlend {
    private final NoiseBoundsProvider recording = this::record;
    private final NoiseBoundsProvider replaying = this::replay;
    private int[] samples = new int[64];
    private int sampleCount;
    private int replayed;
    private GeneratorBounds[] met = new GeneratorBounds[16];
    private NoiseBounds[] ranges = new NoiseBounds[16];
    private double[] shares = new double[16];
    private int metCount;
    private final RoundSamples round = new RoundSamples();
    private Links links;
    private int group;
    private int[] generators = new int[16];
    private NoiseBounds[] bounds = new NoiseBounds[16];
    private int size;
    private GeneratorBounds recent = GeneratorBounds.NONE;

    void begin() {
        size = 0;
    }

    void add(TerrainGenerators terrain, int group, double x, double z, Links source) {
        IrisInterpolator interpolator = terrain.interpolator(group);
        metCount = 0;
        if (interpolator.getFunction() == InterpolationMethod.ROUND) {
            addRound(terrain, group, x, z, source);
            return;
        }
        links = source;
        this.group = group;
        sampleCount = 0;
        try {
            interpolator.interpolateBounds(x, z, recording);
        } finally {
            links = null;
        }
        if (metCount == 1) {
            append(met[0]);
            return;
        }
        for (int generator = terrain.start(group); generator < terrain.end(group); generator++) {
            boolean varies = false;
            for (int index = 0; index < metCount; index++) {
                ranges[index] = met[index].of(generator);
                varies |= !GeneratorBounds.same(ranges[index], ranges[0]);
            }
            if (varies) {
                replayed = 0;
                append(generator, interpolator.interpolateBounds(x, z, replaying));
            } else if (metCount > 0) {
                append(generator, ranges[0]);
            }
        }
    }

    private void addRound(TerrainGenerators terrain, int group, double x, double z, Links source) {
        round.around(Math.round(x), Math.round(z), terrain.interpolator(group).getHorizontalScale());
        for (int point = 0; point < round.size(); point++) {
            int index = meet(source.at(group, round, point));
            shares[index] += round.weight(point);
        }
        if (metCount == 1) {
            append(met[0]);
            return;
        }
        for (int generator = terrain.start(group); generator < terrain.end(group); generator++) {
            NoiseBounds first = met[0].of(generator);
            boolean varies = false;
            double min = 0D;
            double max = 0D;
            for (int index = 1; index < metCount; index++) {
                NoiseBounds range = met[index].of(generator);
                varies |= !GeneratorBounds.same(range, first);
                min += shares[index] * (range.min() - first.min());
                max += shares[index] * (range.max() - first.max());
            }
            append(generator, varies ? new NoiseBounds(first.min() + min / round.total(), first.max() + max / round.total()) : first);
        }
    }

    /** The blended ranges of the groups added since {@link #begin()}: the previous result again when they are equal. */
    GeneratorBounds result() {
        if (size == 0) {
            return GeneratorBounds.NONE;
        }
        if (!recent.matches(generators, bounds, size)) {
            recent = new GeneratorBounds(Arrays.copyOf(generators, size), Arrays.copyOf(bounds, size));
        }
        return recent;
    }

    private void append(int generator, NoiseBounds range) {
        if (range.min() == 0D && range.max() == 0D) {
            return;
        }
        if (size == generators.length) {
            generators = Arrays.copyOf(generators, size * 2);
            bounds = Arrays.copyOf(bounds, size * 2);
        }
        generators[size] = generator;
        bounds[size++] = range;
    }

    private void append(GeneratorBounds everywhere) {
        for (int position = 0; position < everywhere.size(); position++) {
            append(everywhere.generator(position), everywhere.bounds(position));
        }
    }

    private NoiseBounds record(double x, double z) {
        int index = meet(links.at(group, x, z));
        if (sampleCount == samples.length) {
            samples = Arrays.copyOf(samples, sampleCount * 2);
        }
        samples[sampleCount++] = index;
        return GeneratorBounds.FLAT;
    }

    private int meet(GeneratorBounds linked) {
        int index = 0;
        while (index < metCount && met[index] != linked) {
            index++;
        }
        if (index == metCount) {
            if (metCount == met.length) {
                met = Arrays.copyOf(met, metCount * 2);
                ranges = Arrays.copyOf(ranges, metCount * 2);
                shares = Arrays.copyOf(shares, metCount * 2);
            }
            shares[metCount] = 0D;
            met[metCount++] = linked;
        }
        return index;
    }

    private NoiseBounds replay(double x, double z) {
        return ranges[samples[replayed++]];
    }

    /** What the biome at a place gives the generators of a group. Equal answers should be one instance. */
    @FunctionalInterface
    interface Links {
        GeneratorBounds at(int group, double x, double z);

        /** The same for a point of a round blend. Neighbouring places ask for the same points again. */
        default GeneratorBounds at(int group, RoundSamples points, int index) {
            return at(group, points.x(index), points.z(index));
        }
    }
}
