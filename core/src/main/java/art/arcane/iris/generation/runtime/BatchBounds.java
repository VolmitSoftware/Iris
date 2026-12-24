package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.bake.TerrainProgram;
import art.arcane.iris.generation.noise.TerrainBatchScratch;

import java.util.Arrays;

/** The columns of a batch sorted by generator, so every noise runs once and only over the columns that need it. */
final class BatchBounds {
    private int[] counts = new int[0];
    private int[][] columns = new int[0][];
    private double[][] lows = new double[0][];
    private double[][] highs = new double[0][];
    private int generators;

    void begin(int generatorCount) {
        generators = generatorCount;
        if (counts.length < generatorCount) {
            counts = new int[generatorCount];
            columns = Arrays.copyOf(columns, generatorCount);
            lows = Arrays.copyOf(lows, generatorCount);
            highs = Arrays.copyOf(highs, generatorCount);
        } else {
            Arrays.fill(counts, 0, generatorCount, 0);
        }
    }

    void add(int column, ColumnBounds bounds) {
        for (int position = 0; position < bounds.size(); position++) {
            int generator = bounds.generator(position);
            int count = counts[generator];
            if (columns[generator] == null || columns[generator].length == count) {
                grow(generator, Math.max(256, count * 2));
            }
            columns[generator][count] = column;
            lows[generator][count] = bounds.low(position);
            highs[generator][count] = bounds.high(position);
            counts[generator] = count + 1;
        }
    }

    /** Adds every generator's heights in the order a single column adds them, and returns how many noises ran. */
    long addHeights(TerrainProgram program, TerrainBatchScratch scratch, double[] xs, double[] zs, double[] heights) {
        long evaluations = 0L;
        for (int generator = 0; generator < generators; generator++) {
            if (counts[generator] > 0) {
                evaluations += program.addHeights(generator, scratch, xs, zs, columns[generator], counts[generator],
                        lows[generator], highs[generator], heights);
            }
        }
        return evaluations;
    }

    private void grow(int generator, int capacity) {
        columns[generator] = columns[generator] == null ? new int[capacity] : Arrays.copyOf(columns[generator], capacity);
        lows[generator] = lows[generator] == null ? new double[capacity] : Arrays.copyOf(lows[generator], capacity);
        highs[generator] = highs[generator] == null ? new double[capacity] : Arrays.copyOf(highs[generator], capacity);
    }
}
