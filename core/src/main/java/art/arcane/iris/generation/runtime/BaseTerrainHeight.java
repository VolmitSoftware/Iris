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

package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.bake.GeneratorEvaluations;
import art.arcane.iris.generation.bake.TerrainProgram;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.image.IrisImageMapRuntime;
import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.generation.noise.IrisShapedGeneratorStyle;
import art.arcane.iris.generation.noise.TerrainBatchScratch;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.ProceduralTerrainHeightSampler;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.interpolation.NoiseBounds;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.stream.ProceduralStream;

import java.util.Arrays;
import java.util.Map;

/**
 * The procedural base terrain height of a column: every generator group's height between its sampled noise bounds,
 * plus the fluid height and the overlay noise, clamped to the world and passed through the terrain image maps.
 */
final class BaseTerrainHeight {
    private static final long HEIGHT_SEED_OFFSET = 239945L;
    private static final long NEGATIVE_ZERO_BITS = Double.doubleToRawLongBits(-0D);
    private static final int CHUNK_COLUMNS = 256;
    private static final ThreadLocal<TerrainBatchScratch> BATCH_SCRATCH = ThreadLocal.withInitial(TerrainBatchScratch::new);

    private final Engine engine;
    private final PackRuntime packRuntime;
    private final IrisImageMapRuntime imageMaps;
    private final NoiseBoundsGrid grid;
    private final TerrainGenerators generators;
    private final Map<IrisBiome, GeneratorGroup[]> buffetGroups;
    private final double fluidHeight;
    private final ProceduralStream<Double> overlay;
    private final ProceduralTerrainHeightSampler procedural;
    private final boolean batched;
    private final boolean chunkBatched;
    private final NoiseBoundsGrid.GroupHeight groupHeight = this::groupHeight;
    private volatile TerrainProgram program;
    private volatile SharedBaseHeights sharedHeights;

    BaseTerrainHeight(Engine engine, PackRuntime packRuntime, RNG rng, IrisImageMapRuntime imageMaps, NoiseBoundsGrid grid,
                      Map<IrisBiome, GeneratorGroup[]> buffetGroups, boolean naturalBiomesFixed) {
        IrisDimension dimension = engine.getDimension();
        this.engine = engine;
        this.packRuntime = packRuntime;
        this.imageMaps = imageMaps;
        this.grid = grid;
        this.generators = grid.generators();
        this.buffetGroups = buffetGroups;
        this.fluidHeight = dimension.getFluidHeight();
        this.chunkBatched = dimension.getTerrainSamplingStep() == 1 && buffetGroups.isEmpty();
        this.batched = supportsBatch(dimension, generators, !buffetGroups.isEmpty(), naturalBiomesFixed);
        this.overlay = overlayStream(dimension.getOverlayNoise(), rng, packRuntime);
        this.procedural = new ProceduralTerrainHeightSampler(
                (x, z) -> height(x, z, engine.getSeedManager().getHeight()),
                dimension.getTerrainSamplingStep());
    }

    /**
     * Whether whole batches of columns can run through the compiled terrain program: every generator and overlay
     * must be a plain noise graph, and the base biome a column samples must not depend on anything but its spot.
     */
    static boolean supportsBatch(IrisDimension dimension, TerrainGenerators generators, boolean buffet, boolean naturalBiomesFixed) {
        if (dimension.getTerrainSamplingStep() != 1 || buffet || !naturalBiomesFixed || !generators.supportsBatch()) {
            return false;
        }
        for (IrisShapedGeneratorStyle overlay : dimension.getOverlayNoise()) {
            if (overlay.getClass() != IrisShapedGeneratorStyle.class) {
                return false;
            }
            for (IrisGeneratorStyle style = overlay.getGenerator(); style != null; style = style.getFracture()) {
                if (style.getClass() != IrisGeneratorStyle.class || style.getExpression() != null) {
                    return false;
                }
            }
        }
        return true;
    }

    private static ProceduralStream<Double> overlayStream(KList<IrisShapedGeneratorStyle> overlayNoise, RNG rng, PackRuntime packRuntime) {
        if (overlayNoise.isEmpty()) {
            return ProceduralStream.ofDouble((x, z) -> 0.0D);
        }
        return ProceduralStream.ofDouble((x, z) -> {
            double value = 0D;

            for (IrisShapedGeneratorStyle style : overlayNoise) {
                value += style.get(rng, packRuntime, x, z);
            }

            return value;
        });
    }

    ProceduralStream<Double> overlay() {
        return overlay;
    }

    boolean batched() {
        return batched;
    }

    double procedural(double x, double z) {
        return procedural.sample(x, z);
    }

    /** The base height a column has before Terrain3D, transitions or hydrology touch it; whole columns are memoized. */
    double unblendedNaturalHeight(double x, double z) {
        if (!memoColumn(x) || !memoColumn(z)) {
            return imageMaps.sampleTerrainHeight(x, z, procedural.sample(x, z));
        }
        SharedBaseHeights memo = sharedHeights();
        double known = memo.get((int) x, (int) z);
        if (!Double.isNaN(known)) {
            return known;
        }
        double height = imageMaps.sampleTerrainHeight(x, z, procedural.sample(x, z));
        memo.put((int) x, (int) z, height);
        return height;
    }

    private static boolean memoColumn(double coordinate) {
        return (int) coordinate == coordinate && Double.doubleToRawLongBits(coordinate) != NEGATIVE_ZERO_BITS;
    }

    /** Fills the memoized base heights of a run of columns, computing the missing ones as one batch. */
    void batchMemoized(int[] xs, int[] zs, int from, int count, double[] heights) {
        SharedBaseHeights memo = sharedHeights();
        TerrainBatchScratch scratch = BATCH_SCRATCH.get();
        int mark = scratch.mark();
        int indexMark = scratch.indexMark();
        try {
            double[] batchXs = scratch.buffer(count);
            double[] batchZs = scratch.buffer(count);
            double[] computed = scratch.buffer(count);
            int[] slots = scratch.indices(count);
            int missing = 0;
            for (int index = 0; index < count; index++) {
                int x = xs[from + index];
                int z = zs[from + index];
                double known = memo.get(x, z);
                if (Double.isNaN(known)) {
                    batchXs[missing] = x;
                    batchZs[missing] = z;
                    slots[missing++] = index;
                } else {
                    heights[index] = known;
                }
            }
            if (missing > 0) {
                batchHeights(scratch, batchXs, batchZs, missing, computed);
                for (int index = 0; index < missing; index++) {
                    heights[slots[index]] = computed[index];
                    memo.put((int) batchXs[index], (int) batchZs[index], computed[index]);
                }
            }
        } finally {
            scratch.reset(mark);
            scratch.resetIndices(indexMark);
        }
    }

    private void batchHeights(TerrainBatchScratch scratch, double[] xs, double[] zs, int size, double[] values) {
        NoiseBoundsGrid.Columns columns = new NoiseBoundsGrid.Columns(xs, zs, size, scratch.buffer(size), scratch.buffer(size));
        Arrays.fill(values, 0, size, 0D);
        TerrainProgram terrainProgram = program();
        long evaluations = 0L;
        for (int group = 0; group < generators.groupCount(); group++) {
            if (generators.silent(group)) {
                continue;
            }
            grid.columnBounds(group, columns);
            evaluations += terrainProgram.accumulate(group, scratch, xs, zs, size, columns.lows(), columns.highs(), values);
        }
        GeneratorEvaluations.batched(evaluations);
        for (int index = 0; index < size; index++) {
            values[index] = finish(xs[index], zs[index], values[index]);
        }
    }

    /** Bakes the base heights of the chunk's missing columns, as one batch when the dimension allows it. */
    void bakeChunk(int chunkX, int chunkZ, long[] missing, double[] values) {
        int originX = chunkX << 4;
        int originZ = chunkZ << 4;
        if (!chunkBatched) {
            for (int index = 0; index < CHUNK_COLUMNS; index++) {
                if (isMissing(missing, index)) {
                    values[index] = unblendedNaturalHeight(originX + (index & 15), originZ + (index >> 4));
                }
            }
            return;
        }
        TerrainBatchScratch scratch = BATCH_SCRATCH.get();
        int mark = scratch.mark();
        int indexMark = scratch.indexMark();
        try {
            bakeChunkBatch(scratch, originX, originZ, missing, values);
        } finally {
            scratch.reset(mark);
            scratch.resetIndices(indexMark);
        }
    }

    private void bakeChunkBatch(TerrainBatchScratch scratch, int originX, int originZ, long[] missing, double[] values) {
        double[] xs = scratch.buffer(CHUNK_COLUMNS);
        double[] zs = scratch.buffer(CHUNK_COLUMNS);
        double[] lows = scratch.buffer(CHUNK_COLUMNS);
        double[] highs = scratch.buffer(CHUNK_COLUMNS);
        double[] heights = scratch.buffer(CHUNK_COLUMNS);
        int[] columnIndices = scratch.indices(CHUNK_COLUMNS);
        int count = 0;
        for (int index = 0; index < CHUNK_COLUMNS; index++) {
            if (isMissing(missing, index)) {
                xs[count] = originX + (index & 15);
                zs[count] = originZ + (index >> 4);
                heights[count] = 0D;
                columnIndices[count++] = index;
            }
        }
        if (count == 0) {
            return;
        }
        TerrainProgram terrainProgram = program();
        NoiseBoundsGrid.Columns columns = new NoiseBoundsGrid.Columns(xs, zs, count, lows, highs);
        long evaluations = 0L;
        for (int group = 0; group < generators.groupCount(); group++) {
            if (generators.silent(group) || !grid.chunkColumnBounds(group, originX, originZ, columns)) {
                continue;
            }
            evaluations += terrainProgram.accumulate(group, scratch, xs, zs, count, lows, highs, heights);
        }
        for (int index = 0; index < count; index++) {
            values[columnIndices[index]] = finish(xs[index], zs[index], heights[index]);
        }
        GeneratorEvaluations.bakedChunk(evaluations);
    }

    private static boolean isMissing(long[] missing, int index) {
        return (missing[index >>> 6] & (1L << (index & 63))) != 0L;
    }

    private double finish(double x, double z, double interpolated) {
        double height = Math.max(Math.min(interpolated + fluidHeight + overlay.get(x, z), engine.getHeight()), 0);
        return imageMaps.sampleTerrainHeight(x, z, height);
    }

    private double height(double x, double z, long seed) {
        return Math.max(Math.min(interpolatedHeight(x, z, seed) + fluidHeight + overlay.get(x, z), engine.getHeight()), 0);
    }

    private double interpolatedHeight(double x, double z, long seed) {
        if (buffetGroups.isEmpty()) {
            return grid.sumGroupHeights(x, z, seed + HEIGHT_SEED_OFFSET, groupHeight);
        }
        double h = 0;
        IrisBiome biome = grid.biomes().focusedBiome(x, z);
        for (GeneratorGroup group : buffetGroups.get(biome)) {
            NoiseBounds bounds = generators.biomeBounds(group.interpolator(), biome);
            h += TerrainGenerators.averageHeight(packRuntime, group.generators(), bounds.min(), bounds.max(), x, z, seed + HEIGHT_SEED_OFFSET);
        }
        return h;
    }

    private double groupHeight(int group, double low, double high, double x, double z, long heightSeed) {
        TerrainProgram terrainProgram = program();
        if (terrainProgram.heightSeed() != heightSeed) {
            return TerrainGenerators.averageHeight(packRuntime, generators.generators(group), low, high, x, z, heightSeed);
        }
        return terrainProgram.average(group, BATCH_SCRATCH.get(), low, high, x, z);
    }

    private TerrainProgram program() {
        TerrainProgram compiled = program;
        if (compiled == null) {
            synchronized (this) {
                compiled = program;
                if (compiled == null) {
                    compiled = TerrainProgram.compile(packRuntime, generators.generatorsByGroup(),
                            engine.getSeedManager().getHeight() + HEIGHT_SEED_OFFSET);
                    program = compiled;
                }
            }
        }
        return compiled;
    }

    private SharedBaseHeights sharedHeights() {
        SharedBaseHeights shared = sharedHeights;
        if (shared == null) {
            synchronized (this) {
                shared = sharedHeights;
                if (shared == null) {
                    shared = new SharedBaseHeights(SharedBaseHeights.capacityFor(Runtime.getRuntime().maxMemory()));
                    sharedHeights = shared;
                }
            }
        }
        return shared;
    }
}
