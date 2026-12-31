package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.cave.CaveCavern;
import art.arcane.iris.generation.cave.CavePillars;
import art.arcane.iris.generation.cave.IrisCave;
import art.arcane.iris.generation.cave.IrisCaveProfile;
import art.arcane.iris.generation.cave.field.CngNoiseFactory;
import art.arcane.iris.generation.cave.field.HeightBand;
import art.arcane.iris.generation.hydrology.underground.WaterCaveCorridor;

import java.util.Arrays;

/** One cave design carved on its own, without the caves, biomes and regions around it. */
final class CaveDesign {
    private static final int COLUMNS = 256;

    private final long seed;
    private final boolean fluid;
    private final IrisCaveCarver3D noise;
    private final NamedCaveCarving.Shape shape;

    /** @param offset moves a shape to another seed */
    static CaveDesign of(CaveWorld world, IrisCave cave, long offset) {
        if (!cave.shaped()) {
            return of(world, cave.noise());
        }
        long seed = cave.generationSeed(world.seed()) + offset;
        return new CaveDesign(seed, cave.allowFluid(), null, new NamedCaveCarving.Shape(world, new CngNoiseFactory(world.noise()), cave, seed, null));
    }

    static CaveDesign of(CaveWorld world, IrisCaveProfile profile) {
        if (profile == null) throw new IllegalArgumentException("Cave design is unavailable");
        if (!profile.isEnabled()) throw new IllegalArgumentException("This profile is disabled");
        return new CaveDesign(world.seed(), profile.isAllowFluid(), new IrisCaveCarver3D(world, profile, new CaveDensityGrid(world.height())), null);
    }

    private CaveDesign(long seed, boolean fluid, IrisCaveCarver3D noise, NamedCaveCarving.Shape shape) {
        this.seed = seed;
        this.fluid = fluid;
        this.noise = noise;
        this.shape = shape;
    }

    long seed() {
        return seed;
    }

    boolean hasDensity() {
        return noise != null;
    }

    /** Whether a block may depend on the blocks around it, down to two below and up to one above. */
    boolean hasFluid() {
        return fluid;
    }

    double density(CaveCarveScratch scratch, int x, int y, int z) {
        return noise.sampleDensityOptimized(scratch, x, y, z);
    }

    /** The biome that paints the pillars, or null where they show their surroundings. */
    String pillarBiome() {
        return shape == null ? null : shape.cave.cavern().flatMap(CaveCavern::pillars)
                .filter(pillars -> !pillars.forms().isEmpty() && !pillars.biome().isBlank())
                .map(CavePillars::biome).orElse(null);
    }

    /**
     * Carves one chunk inside {@code band}, where it comes out as it would without one.
     *
     * @param weights 1 in the columns to carve and 0 in the others
     * @param surface the ground of each column
     * @param pillars is told the rock that pillars keep
     */
    void carve(CaveCellSink cells, int chunkX, int chunkZ, double[] weights, int[] surface, HeightBand band, StandingPillars pillars) {
        if (noise != null) {
            noise.carve(cells, chunkX, chunkZ, weights, surface, band);
            return;
        }
        NamedCaveCarving.Mask mask = new NamedCaveCarving.Mask(shape.cave, weights);
        long[] wet = new long[COLUMNS];
        Arrays.fill(wet, SurfaceFluidBoundaryPlan.boundary(Integer.MAX_VALUE, Integer.MAX_VALUE));
        NamedCaveCarving.Terrain terrain = new NamedCaveCarving.Terrain(surface, wet, null, null, null, 0, null, null, null, WaterCaveCorridor.NONE,
                null);
        shape.carve(chunkX << 4, chunkZ << 4, mask, terrain, band, new boolean[COLUMNS], cells, pillars, false);
    }
}
