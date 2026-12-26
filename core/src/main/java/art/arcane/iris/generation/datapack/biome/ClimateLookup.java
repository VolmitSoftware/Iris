package art.arcane.iris.generation.datapack.biome;

import java.util.Arrays;

/** Finds biomes for one climate after another. Of two equally near biomes it keeps the one that it found last, as the game does. */
final class ClimateLookup {
    private final ClimateTree[] regions;
    private final int[] leaves;

    /** @param regions the first is that of the dimension itself */
    ClimateLookup(ClimateTree[] regions) {
        this.regions = regions;
        leaves = new int[regions.length];
        forget();
    }

    void forget() {
        Arrays.fill(leaves, ClimateTree.NONE);
    }

    int biome(int region, long[] climate) {
        int biome = find(region, climate);
        return biome == ClimateTree.OWN ? find(0, climate) : biome;
    }

    private int find(int region, long[] climate) {
        leaves[region] = regions[region].find(climate, leaves[region]);
        return regions[region].biome(leaves[region]);
    }

    /** Whether another biome is as near to the climate that {@link #biome} was just asked for, so that the one before decided. */
    boolean isTied(int region, long[] climate) {
        ClimateTree tree = regions[region];
        return tree.isTied(climate, leaves[region])
                || tree.biome(leaves[region]) == ClimateTree.OWN && regions[0].isTied(climate, leaves[0]);
    }
}
