package art.arcane.iris.generation.bake;

import art.arcane.iris.generation.noise.GeneratorProgram;
import art.arcane.iris.generation.noise.IrisGenerator;
import art.arcane.iris.generation.noise.NoiseRuntime;
import art.arcane.iris.generation.noise.TerrainBatchScratch;
import art.arcane.volmlib.util.math.M;

import java.util.function.Function;

/** The compiled noises of a dimension's terrain generators. Each one turns its own height range into blocks. */
public final class TerrainProgram {
    private final NoiseRuntime[] runtimes;
    private final IrisGenerator[] generators;
    private final GeneratorProgram[] programs;
    private final long heightSeed;

    private TerrainProgram(NoiseRuntime[] runtimes, IrisGenerator[] generators, GeneratorProgram[] programs, long heightSeed) {
        this.runtimes = runtimes;
        this.generators = generators;
        this.programs = programs;
        this.heightSeed = heightSeed;
    }

    /** @param owners the runtime that keeps the noise of a generator */
    public static TerrainProgram compile(Function<IrisGenerator, ? extends NoiseRuntime> owners, IrisGenerator[] generators, long heightSeed) {
        NoiseRuntime[] runtimes = new NoiseRuntime[generators.length];
        GeneratorProgram[] programs = new GeneratorProgram[generators.length];
        for (int index = 0; index < generators.length; index++) {
            runtimes[index] = owners.apply(generators[index]);
            programs[index] = generators[index].supportsBatch() ? generators[index].compileProgram(runtimes[index], heightSeed) : null;
        }
        return new TerrainProgram(runtimes, generators, programs, heightSeed);
    }

    /** The noise runs only when the range leaves it something to decide. */
    public double height(int generator, TerrainBatchScratch scratch, double low, double high, double x, double z) {
        requireFinite(generator, low, high, x, z);
        if (low == high) {
            return low;
        }
        GeneratorEvaluations.scalar(1);
        GeneratorProgram program = programs[generator];
        double noise = program != null ? program.height(scratch, x, z) : generators[generator].getHeight(runtimes[generator], x, z, heightSeed);
        requireFinite(generator, noise, low, high, x, z);
        return M.lerp(low, high, noise);
    }

    /** Adds what {@link #height} returns for every listed column to its entry in {@code heights}. */
    public long addHeights(int generator, TerrainBatchScratch scratch, double[] xs, double[] zs, int[] columns, int count,
                           double[] lows, double[] highs, double[] heights) {
        int mark = scratch.mark();
        int indexMark = scratch.indexMark();
        try {
            double[] activeX = scratch.buffer(count);
            double[] activeZ = scratch.buffer(count);
            int[] active = scratch.indices(count);
            int activeCount = 0;
            for (int index = 0; index < count; index++) {
                int column = columns[index];
                requireFinite(generator, lows[index], highs[index], xs[column], zs[column]);
                if (lows[index] == highs[index]) {
                    heights[column] += lows[index];
                    continue;
                }
                activeX[activeCount] = xs[column];
                activeZ[activeCount] = zs[column];
                active[activeCount++] = index;
            }
            if (activeCount == 0) {
                return 0L;
            }
            double[] noise = scratch.buffer(activeCount);
            GeneratorProgram program = programs[generator];
            if (program != null) {
                program.heights(scratch, activeX, activeZ, activeCount, noise);
            } else {
                for (int index = 0; index < activeCount; index++) {
                    noise[index] = generators[generator].getHeight(runtimes[generator], activeX[index], activeZ[index], heightSeed);
                }
            }
            for (int index = 0; index < activeCount; index++) {
                double low = lows[active[index]];
                double high = highs[active[index]];
                requireFinite(generator, noise[index], low, high, activeX[index], activeZ[index]);
                heights[columns[active[index]]] += M.lerp(low, high, noise[index]);
            }
            return activeCount;
        } finally {
            scratch.reset(mark);
            scratch.resetIndices(indexMark);
        }
    }

    private void requireFinite(int generator, double low, double high, double x, double z) {
        if (!Double.isFinite(low) || !Double.isFinite(high)) {
            throw new IllegalStateException("Terrain generator bounds were not finite at " + x + "," + z
                    + " (generator=" + generators[generator].getLoadKey() + ", bounds=" + low + ".." + high + ").");
        }
    }

    private void requireFinite(int generator, double noise, double low, double high, double x, double z) {
        if (!Double.isFinite(noise)) {
            throw new IllegalStateException("Terrain generator noise was not finite at " + x + "," + z
                    + " (generator=" + generators[generator].getLoadKey() + ", noise=" + noise
                    + ", bounds=" + low + ".." + high + ").");
        }
    }
}
