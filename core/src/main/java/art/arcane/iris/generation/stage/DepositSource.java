package art.arcane.iris.generation.stage;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.iris.generation.decoration.IrisDepositGenerator;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * A deposit and the columns of a chunk in which its clumps may begin.
 *
 * @param region null when the columns of every region count
 * @param biome  null when the columns of every biome count
 */
record DepositSource(IrisDepositGenerator generator, @Nullable IrisRegion region, @Nullable IrisBiome biome) {
    private static final int WIDTH = 16;
    private static final int MIDDLE = 7;

    /** Those of the dimension, then of regions, then of biomes. A chunk without land takes the region and the biome at its middle. */
    static List<DepositSource> of(IrisDimension dimension, ChunkContext context, boolean hasLand) {
        List<DepositSource> sources = new ArrayList<>();
        dimension.getDeposits().forEach(generator -> sources.add(new DepositSource(generator, null, null)));
        if (!hasLand) {
            context.getRegion().get(MIDDLE, MIDDLE).getDeposits().forEach(generator -> sources.add(new DepositSource(generator, null, null)));
            context.getBiome().get(MIDDLE, MIDDLE).getDeposits().forEach(generator -> sources.add(new DepositSource(generator, null, null)));
            return sources;
        }
        List<IrisRegion> regions = new ArrayList<>();
        List<IrisBiome> biomes = new ArrayList<>();
        for (int x = 0; x < WIDTH; x++) {
            for (int z = 0; z < WIDTH; z++) {
                addNew(regions, context.getRegion().get(x, z));
                addNew(biomes, context.getBiome().get(x, z));
            }
        }
        regions.forEach(region -> region.getDeposits().forEach(generator -> sources.add(new DepositSource(generator, region, null))));
        biomes.forEach(biome -> biome.getDeposits().forEach(generator -> sources.add(new DepositSource(generator, null, biome))));
        return sources;
    }

    private static <T> void addNew(List<T> known, T value) {
        for (T other : known) {
            if (other == value) {
                return;
            }
        }
        known.add(value);
    }

    boolean holds(ChunkContext context, int x, int z) {
        return (region == null || context.getRegion().get(x, z) == region) && (biome == null || context.getBiome().get(x, z) == biome);
    }
}
