/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package art.arcane.iris.generation.mantle;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinWorkerThread;

/**
 * Splits a large carve across the fork-join pool the carve already runs in. Workers classify bands of heights
 * into a shared flag array, or sample lattice tiles into a shared density array; the carving thread then writes
 * the results in its usual order. Only profiles without expressions qualify, since expressions may read state
 * that is not safe to evaluate concurrently.
 */
final class CaveParallelDensity {
    private static final int MINIMUM_ROWS = 64;
    private static final int MINIMUM_CLASSIFIED_CELLS = 16_384;
    private static final int MINIMUM_LATTICE_SAMPLES = 4096;
    private static final int MAXIMUM_WORKERS = 4;
    private static final int LATTICE_TILES = 64;
    private static final int[] LATTICE_TILE_OFFSETS = {0, 1, 16, 17};

    private final CaveDensityField field;
    private final CaveDensitySampler sampler;

    CaveParallelDensity(CaveDensityField field, CaveDensitySampler sampler) {
        this.field = field;
        this.sampler = sampler;
    }

    @FunctionalInterface
    interface RowClassifier {
        void classify(int minimumY, int maximumY, byte[] classified);
    }

    byte[] classifyRows(CaveColumnPlan columns, int maximumY, RowClassifier classifier) {
        int minimumY = columns.minY;
        int height = maximumY - minimumY + 1;
        if (height < MINIMUM_ROWS || (long) height * columns.activeCount < MINIMUM_CLASSIFIED_CELLS) {
            return null;
        }
        ForkJoinPool pool = densityPool();
        if (pool == null) {
            return null;
        }
        int workers = workers(pool);
        byte[] classified = new byte[Math.multiplyExact(height, 256)];
        int rows = Math.ceilDiv(height, workers);
        List<Runnable> tasks = new ArrayList<>(workers);
        for (int index = 0; index < workers; index++) {
            int fromY = minimumY + index * rows;
            int toY = Math.min(maximumY, fromY + rows - 1);
            if (fromY <= toY) {
                tasks.add(() -> classifier.classify(fromY, toY, classified));
            }
        }
        CaveDensityTasks.run(tasks, pool);
        return classified;
    }

    /**
     * Samples the full density at the first column of every 2x2 tile, every {@code step} blocks up to the tallest
     * carving column of the tile. Tile {@code t} covers local {@code x = (t / 8) * 2} and {@code z = (t % 8) * 2};
     * its samples start at {@code t * rows}.
     */
    double[] sampleLattice(CaveColumnPlan columns, int step) {
        int rows = (columns.maxY - columns.minY) / step + 1;
        if (rows < MINIMUM_ROWS) {
            return null;
        }
        ForkJoinPool pool = densityPool();
        if (pool == null) {
            return null;
        }
        int workers = workers(pool);
        int[] tileTops = new int[LATTICE_TILES];
        if (prepareTileTops(columns, step, tileTops) < MINIMUM_LATTICE_SAMPLES) {
            return null;
        }
        double[] densities = new double[Math.multiplyExact(rows, LATTICE_TILES)];
        LatticeJob job = new LatticeJob(columns.x0, columns.z0, columns.minY, step, rows, tileTops);
        int tilesPerWorker = Math.ceilDiv(LATTICE_TILES, workers);
        List<Runnable> tasks = new ArrayList<>(workers);
        for (int index = 0; index < workers; index++) {
            int firstTile = index * tilesPerWorker;
            int lastTile = Math.min(LATTICE_TILES, firstTile + tilesPerWorker);
            tasks.add(() -> sampleTiles(job, firstTile, lastTile, densities));
        }
        CaveDensityTasks.run(tasks, pool);
        return densities;
    }

    static int tileOf(int localX, int localZ) {
        return (localX >> 1) * 8 + (localZ >> 1);
    }

    private static int prepareTileTops(CaveColumnPlan columns, int step, int[] tileTops) {
        int samples = 0;
        for (int tile = 0; tile < LATTICE_TILES; tile++) {
            int column = (tile >> 3) * 32 + (tile & 7) * 2;
            int top = Integer.MIN_VALUE;
            for (int offset : LATTICE_TILE_OFFSETS) {
                if (!Double.isNaN(columns.passThreshold[column + offset])) {
                    top = Math.max(top, columns.columnMaxY[column + offset]);
                }
            }
            tileTops[tile] = top;
            if (top >= columns.minY) {
                samples += (top - columns.minY) / step + 1;
            }
        }
        return samples;
    }

    private void sampleTiles(LatticeJob job, int firstTile, int lastTile, double[] densities) {
        CaveCarveScratch scratch = new CaveCarveScratch();
        for (int tile = firstTile; tile < lastTile; tile++) {
            int blockX = job.x() + (tile >> 3) * 2;
            int blockZ = job.z() + (tile & 7) * 2;
            int offset = tile * job.rows();
            for (int y = job.minimumY(); y <= job.tileTops()[tile]; y += job.step()) {
                densities[offset++] = sampler.sample(scratch, blockX, y, blockZ);
            }
        }
    }

    private ForkJoinPool densityPool() {
        if (!field.fixedStyles || !(Thread.currentThread() instanceof ForkJoinWorkerThread worker)) {
            return null;
        }
        ForkJoinPool pool = worker.getPool();
        return workers(pool) < 2 ? null : pool;
    }

    private static int workers(ForkJoinPool pool) {
        return Math.min(MAXIMUM_WORKERS, pool.getParallelism());
    }

    private record LatticeJob(int x, int z, int minimumY, int step, int rows, int[] tileTops) {
    }
}
