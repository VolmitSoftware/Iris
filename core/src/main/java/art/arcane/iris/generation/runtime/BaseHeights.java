package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.bake.TerrainProgram;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.noise.IrisGenerator;
import art.arcane.iris.generation.noise.IrisShapedGeneratorStyle;
import art.arcane.iris.generation.noise.NoiseRuntime;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.ProceduralTerrainHeightSampler;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.stream.ProceduralStream;
import lombok.AccessLevel;
import lombok.Getter;

import java.util.Arrays;
import java.util.function.Function;

/**
 * The ground of a dimension before image maps, 3D terrain and rivers: the ranges the biomes around a place give the
 * generators, filled in by the noise of the generators.
 */
final class BaseHeights {
    /** Holds an area of about 1450 by 1450 blocks at the 4-block grid, in at most some 30 MB. */
    private static final int SHARED_CORNER_BOUNDS_CAPACITY = 1 << 17;
    private static final int GENERATOR_SEED_OFFSET = 239945;

    private final TerrainGenerators terrain;
    private final Function<IrisGenerator, ? extends NoiseRuntime> owners;
    private final Ground ground;
    private final Corners corners;
    private final ProceduralTerrainHeightSampler sampler;
    @Getter(AccessLevel.PACKAGE)
    private volatile SharedCornerBounds sharedCornerBounds;
    private volatile TerrainProgram program;

    BaseHeights(TerrainGenerators terrain, Function<IrisGenerator, ? extends NoiseRuntime> owners, Ground ground, Corners corners) {
        this.terrain = terrain;
        this.owners = owners;
        this.ground = ground;
        this.corners = corners;
        sampler = new ProceduralTerrainHeightSampler(this::sample, ground.samplingStep());
    }

    static ProceduralStream<Double> overlay(IrisDimension dimension, RNG seeds, NoiseRuntime runtime) {
        KList<IrisShapedGeneratorStyle> overlayNoise = dimension.getOverlayNoise();
        return overlayNoise.isEmpty()
                ? ProceduralStream.ofDouble((x, z) -> 0.0D)
                : ProceduralStream.ofDouble((x, z) -> {
            double value = 0D;

            for (IrisShapedGeneratorStyle style : overlayNoise) {
                value += style.get(seeds, runtime, x, z);
            }

            return value;
        });
    }

    double get(double x, double z) {
        return sampler.sample(x, z);
    }

    /**
     * Fills in the height of every listed column, for dimensions that sample every column.
     *
     * @return how many generator noises that took
     */
    long fill(HeightScratch scratch, double[] xs, double[] zs, int size, double[] heights) {
        Arrays.fill(heights, 0, size, 0D);
        scratch.columns.begin(terrain.size());
        for (int index = 0; index < size; index++) {
            columnBounds(scratch, xs[index], zs[index]);
            scratch.columns.add(index, scratch.column);
        }
        long evaluations = scratch.columns.addHeights(program(), scratch.noise, xs, zs, heights);
        for (int index = 0; index < size; index++) {
            heights[index] = grounded(xs[index], zs[index], heights[index]);
        }
        return evaluations;
    }

    private double sample(double x, double z) {
        HeightScratch scratch = HeightScratch.POOL.borrow();
        double height;
        try {
            columnBounds(scratch, x, z);
            height = scratch.column.height(program(), scratch.noise, x, z);
        } finally {
            HeightScratch.POOL.release(scratch);
        }
        return grounded(x, z, height);
    }

    private double grounded(double x, double z, double height) {
        return Math.max(Math.min(height + ground.fluid() + ground.overlay().get(x, z), ground.top()), 0);
    }

    private void columnBounds(HeightScratch scratch, double x, double z) {
        ColumnBounds column = scratch.column;
        if (ground.unblended() != null) {
            IrisBiome biome = ground.unblended().get(x, z);
            column.clear();
            for (int group = 0; group < terrain.groups(); group++) {
                column.append(terrain.links(group, biome));
            }
            return;
        }
        int grid = ground.boundsStep();
        int gx = ((int) Math.floor(x)) & -grid;
        int gz = ((int) Math.floor(z)) & -grid;
        double fx = (x - gx) / grid;
        double fz = (z - gz) / grid;
        GeneratorBounds northWest = cornerBounds(scratch.blend, gx, gz);
        GeneratorBounds northEast = fx == 0D ? northWest : cornerBounds(scratch.blend, gx + grid, gz);
        GeneratorBounds southWest = fz == 0D ? northWest : cornerBounds(scratch.blend, gx, gz + grid);
        GeneratorBounds southEast = fz == 0D ? northEast : fx == 0D ? southWest : cornerBounds(scratch.blend, gx + grid, gz + grid);
        column.blend(northWest, northEast, southWest, southEast, fx, fz);
    }

    private GeneratorBounds cornerBounds(BoundsBlend blend, int gx, int gz) {
        SharedCornerBounds shared = sharedCorners();
        GeneratorBounds known = shared.get(gx, gz);
        if (known != null) {
            return known;
        }
        if (GenerationCounter.ENABLED) {
            GenerationCounter.CORNER_STARCASTS.add(terrain.groups());
        }
        GeneratorBounds bounds = corners.sample(blend, gx, gz);
        // A corner that is not finite is a passing sampling fault, so the next sample computes it again.
        if (bounds.finite()) {
            shared.put(gx, gz, bounds);
        }
        return bounds;
    }

    /** Coarse bounds allocate their shared table on the first corner sample. */
    private SharedCornerBounds sharedCorners() {
        SharedCornerBounds shared = sharedCornerBounds;
        if (shared == null) {
            synchronized (this) {
                shared = sharedCornerBounds;
                if (shared == null) {
                    shared = new SharedCornerBounds(SHARED_CORNER_BOUNDS_CAPACITY);
                    sharedCornerBounds = shared;
                }
            }
        }
        return shared;
    }

    private TerrainProgram program() {
        TerrainProgram compiled = program;
        if (compiled == null) {
            synchronized (this) {
                compiled = program;
                if (compiled == null) {
                    compiled = TerrainProgram.compile(owners, terrain.generators(), ground.seed() + GENERATOR_SEED_OFFSET);
                    program = compiled;
                }
            }
        }
        return compiled;
    }

    /**
     * @param boundsStep   the grid at whose corners the biomes around are looked up
     * @param samplingStep the grid whose heights the columns between are interpolated from
     * @param unblended    the biome that alone shapes a column, or null when the biomes around blend
     */
    record Ground(long seed, int boundsStep, int samplingStep, double fluid, double top,
                  ProceduralStream<Double> overlay, ProceduralStream<IrisBiome> unblended) {
    }

    /** Blends what the biomes around a place give the generators. */
    @FunctionalInterface
    interface Corners {
        GeneratorBounds sample(BoundsBlend blend, double x, double z);
    }
}
