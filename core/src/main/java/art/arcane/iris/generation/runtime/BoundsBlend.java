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
    private int[] positions = new int[16];
    private int metCount;
    private final RoundSamples round = new RoundSamples();
    /** The blocks that the points of a round blend lie in, row by row. A blend spans at most three each way. */
    private final RoundLinks.Block[] blocks = new RoundLinks.Block[9];
    private final int[] kindsFrom = new int[9];
    private int[] kindMet = new int[64];
    private long firstRow;
    private long firstColumn;
    private int blockColumns;
    private GeneratorBounds uniform;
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
        double centerX = Math.round(x);
        double centerZ = Math.round(z);
        double scale = terrain.interpolator(group).getHorizontalScale();
        boolean gridded = round.span(centerX, centerZ, scale) && blocks(group, source);
        if (gridded && uniform != null) {
            append(uniform);
            return;
        }
        if (gridded) {
            round.weigh(centerX, centerZ, scale);
            shareBlocks();
        } else {
            round.around(centerX, centerZ, scale);
            for (int point = 0; point < round.size(); point++) {
                int index = meet(source.at(group, round.x(point), round.z(point)));
                shares[index] += round.weight(point);
            }
        }
        if (metCount == 1) {
            append(met[0]);
            return;
        }
        Arrays.fill(positions, 0, metCount, 0);
        for (int generator = nextGenerator(); generator != GeneratorBounds.END; generator = nextGenerator()) {
            NoiseBounds first = take(0, generator);
            boolean varies = false;
            double min = 0D;
            double max = 0D;
            for (int index = 1; index < metCount; index++) {
                NoiseBounds range = take(index, generator);
                varies |= !GeneratorBounds.same(range, first);
                min += shares[index] * (range.min() - first.min());
                max += shares[index] * (range.max() - first.max());
            }
            append(generator, varies ? new NoiseBounds(first.min() + min / round.total(), first.max() + max / round.total()) : first);
        }
    }

    /**
     * Finds the blocks that the points of the round blend lie in. Blocks that all link one range count as one.
     *
     * @return false when nobody keeps them
     */
    private boolean blocks(int group, Links source) {
        firstRow = RoundLinks.blockOf(round.firstRow());
        firstColumn = RoundLinks.blockOf(round.firstColumn());
        long lastRow = RoundLinks.blockOf(round.lastRow());
        long lastColumn = RoundLinks.blockOf(round.lastColumn());
        blockColumns = (int) (lastColumn - firstColumn) + 1;
        int blockCount = 0;
        int kinds = 0;
        uniform = null;
        for (long row = firstRow; row <= lastRow; row++) {
            for (long column = firstColumn; column <= lastColumn; column++) {
                RoundLinks.Block block = source.block(group, row, column);
                if (block == null) {
                    return false;
                }
                // The circle can touch only a corner of a mixed block. A uniform enclosing
                // rectangle proves that weighing the points would give this exact range.
                if (blockCount == 0 || uniform != null) {
                    GeneratorBounds range = block.uniform(round.firstRow(), round.lastRow(), round.firstColumn(), round.lastColumn());
                    uniform = blockCount == 0 || uniform == range ? range : null;
                }
                blocks[blockCount] = block;
                kindsFrom[blockCount++] = kinds;
                kinds += block.kinds();
            }
        }
        if (uniform != null) {
            return true;
        }
        if (kindMet.length < kinds) {
            kindMet = new int[2 * kinds];
        }
        Arrays.fill(kindMet, 0, kinds, -1);
        return true;
    }

    /** Adds up the weight of each range in the blocks, row by row. */
    private void shareBlocks() {
        int point = 0;
        int index = -1;
        double share = 0D;
        for (int line = 0; line < round.lines(); line++) {
            long row = round.firstRow() + line;
            int blockRow = (int) (RoundLinks.blockOf(row) - firstRow) * blockColumns;
            int lineEnd = round.lineEnd(line);
            long column = round.lineColumn(line);
            while (point < lineEnd) {
                int at = blockRow + (int) (RoundLinks.blockOf(column) - firstColumn);
                RoundLinks.Block block = blocks[at];
                int blockEnd = (int) Math.min(lineEnd, point + RoundLinks.nextBlock(column) - column);
                while (point < blockEnd) {
                    int next = meet(at, block.kindAt(row, column++));
                    if (next != index) {
                        if (index >= 0) {
                            shares[index] = share;
                        }
                        index = next;
                        share = shares[index];
                    }
                    share += round.weight(point++);
                }
            }
        }
        shares[index] = share;
    }

    private int meet(int block, int kind) {
        int slot = kindsFrom[block] + kind;
        if (kindMet[slot] < 0) {
            kindMet[slot] = meet(blocks[block].links(kind));
        }
        return kindMet[slot];
    }

    /** The lowest generator that a met range still has to give. */
    private int nextGenerator() {
        int next = GeneratorBounds.END;
        for (int index = 0; index < metCount; index++) {
            next = Math.min(next, met[index].generator(positions[index]));
        }
        return next;
    }

    private NoiseBounds take(int index, int generator) {
        int position = positions[index];
        if (met[index].generator(position) != generator) {
            return GeneratorBounds.FLAT;
        }
        positions[index] = position + 1;
        return met[index].bounds(position);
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
                positions = Arrays.copyOf(positions, metCount * 2);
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

        /** A block of the grid of a round blend, or null when nobody keeps them. */
        default RoundLinks.Block block(int group, long row, long column) {
            return null;
        }
    }
}
