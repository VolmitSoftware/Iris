package art.arcane.iris.generation.locator;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.datapack.terrain.LandDimension;
import art.arcane.iris.generation.land.Land;
import art.arcane.iris.generation.land.LandPlan;
import art.arcane.iris.generation.land.LandRuntime;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** Finds the biomes of land without making its chunks, for searches and maps. */
public final class LandBiomeSampler {
    private static final int DEPTH_STEP = 32;
    private static final int LOWEST_DEPTH = 8;

    private final LandRuntime runtime;

    private LandBiomeSampler(LandRuntime runtime) {
        this.runtime = runtime;
    }

    /** Null when the world has no land. */
    public static @Nullable LandBiomeSampler of(Engine engine) {
        IrisComplex complex = engine.getComplex();
        LandRuntime runtime = complex == null ? null : complex.getLand();
        return runtime == null ? null : new LandBiomeSampler(runtime);
    }

    /** Every biome that a land can have. */
    public List<IrisBiome> biomes() {
        List<IrisBiome> biomes = new ArrayList<>();
        for (Land land : runtime.lands()) {
            for (int biome = 0; biome < land.source().biomes().size(); biome++) {
                biomes.add(runtime.biomes().of(land, biome));
            }
        }
        return biomes;
    }

    public boolean knows(String key) {
        return runtime.lands().stream().anyMatch(land -> land.source().biomes().stream().anyMatch(biome -> biome.id().equals(key)));
    }

    public boolean isLand(int x, int z) {
        return runtime.plan().owner(x, z) != LandPlan.IRIS;
    }

    /** The biome on top of a land column, null in Iris' own ground. */
    public @Nullable IrisBiome surface(int x, int z) {
        int owner = runtime.plan().owner(x, z);
        if (owner == LandPlan.IRIS) {
            return null;
        }
        Land land = runtime.lands().get(owner);
        // Biomes of caves lie under the ground only, so the highest block always has the one that is seen.
        return runtime.biomes().of(land, runtime.biome(land, x, land.source().minY() + land.source().height() - 1, z));
    }

    /** Whether a land column has the biome on top or in its depths. */
    public boolean has(String key, int x, int z) {
        IrisBiome top = surface(x, z);
        if (top == null || key.equals(top.getLoadKey())) {
            return top != null;
        }
        Land land = runtime.lands().get(runtime.plan().owner(x, z));
        LandDimension source = land.source();
        for (int y = source.minY() + LOWEST_DEPTH; y < source.seaLevel(); y += DEPTH_STEP) {
            if (source.biomes().get(runtime.biome(land, x, y, z)).id().equals(key)) {
                return true;
            }
        }
        return false;
    }
}
