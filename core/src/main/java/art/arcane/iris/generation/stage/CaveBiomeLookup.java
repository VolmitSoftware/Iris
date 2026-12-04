package art.arcane.iris.generation.stage;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.mantle.CaveTerrainSnapshot;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.terrain.Terrain3DColumn;
import art.arcane.volmlib.util.math.BlockPosition;
import art.arcane.volmlib.util.matter.MatterCavern;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

import java.util.Map;

/**
 * The biome a cave boundary paints with: an authored subterrain room first, the surface biome inside a natural terrain
 * opening, then a cavern's custom biome, and otherwise the cave biome blended with a neighbour a few blocks away. One
 * lookup serves one chunk pass and remembers the cave and custom biomes it resolved.
 */
final class CaveBiomeLookup {
    private static final int CAVE_BIOME_BLEND_RADIUS = 3;
    private static final int CAVE_BIOME_BLEND_CENTER_WEIGHT = 4;
    private static final int CAVE_BIOME_BLEND_TOTAL_WEIGHT = 8;
    private static final long RANDOM_MULTIPLIER = 0x5DEECE66DL;
    private static final long RANDOM_ADDEND = 0xBL;
    private static final long RANDOM_MASK = (1L << 48) - 1;

    private final CaveInputs inputs;
    private final long blendSeed;
    private final Long2ObjectOpenHashMap<IrisBiome> caveBiomeCache;
    private final Map<String, IrisBiome> customBiomeCache;

    CaveBiomeLookup(CaveInputs inputs, long blendSeed, Long2ObjectOpenHashMap<IrisBiome> caveBiomeCache,
                    Map<String, IrisBiome> customBiomeCache) {
        this.inputs = inputs;
        this.blendSeed = blendSeed;
        this.caveBiomeCache = caveBiomeCache;
        this.customBiomeCache = customBiomeCache;
    }

    CaveInputs inputs() {
        return inputs;
    }

    IrisBiome boundaryBiome(CaveTerrainSnapshot terrain, int x, int y, int z, int worldX, int worldZ) {
        MatterCavern cavern = terrain == null ? null : terrain.composedCavern(x, y, z);
        return cavernBiome(cavern, worldX, y, worldZ);
    }

    IrisBiome cavernBiome(MatterCavern cavern, int worldX, int y, int worldZ) {
        IrisBiome featureBiome = inputs.cells.biome(worldX, y, worldZ);
        if (featureBiome != null) {
            return featureBiome;
        }
        if (isNaturalTerrainOpening(inputs.engine, inputs.complex, worldX, y, worldZ)) {
            return inputs.complex.getTrueBiomeStream().get(worldX, worldZ);
        }
        if (cavern != null && !cavern.getCustomBiome().isEmpty()) {
            return customBiome(cavern.getCustomBiome());
        }
        return caveBiome(worldX, y, worldZ);
    }

    static boolean isNaturalTerrainOpening(Engine engine, IrisComplex complex, int x, int y, int z) {
        if (complex.getTerrainTransform() == null) {
            return complex.isTerrain3DOpening(x, y, z);
        }
        if (!complex.hasTerrain3D()) {
            return false;
        }
        Terrain3DColumn column = naturalOpeningColumn(complex, x, z);
        return column != null && y >= column.minY() && y < column.topY() && !column.isSolid(y)
                && !engine.isAdditionalTerrainOwned(x, y, z);
    }

    static Terrain3DColumn naturalOpeningColumn(IrisComplex complex, int x, int z) {
        return complex.hydrologyOwnsTerrain(x, z) ? null : complex.naturalTerrainColumn(x, z);
    }

    IrisBiome caveBiome(int x, int y, int z) {
        IrisBiome center = sampleCaveBiome(x, y, z);
        if (center == null) {
            return null;
        }

        int roll = Math.floorMod(caveBlendRandom(blendSeed, x, y, z), CAVE_BIOME_BLEND_TOTAL_WEIGHT);
        if (roll < CAVE_BIOME_BLEND_CENTER_WEIGHT) {
            return center;
        }
        roll -= CAVE_BIOME_BLEND_CENTER_WEIGHT;
        IrisBiome neighbor = switch (roll) {
            case 0 -> sampleCaveBiome(x + CAVE_BIOME_BLEND_RADIUS, y, z);
            case 1 -> sampleCaveBiome(x - CAVE_BIOME_BLEND_RADIUS, y, z);
            case 2 -> sampleCaveBiome(x, y, z + CAVE_BIOME_BLEND_RADIUS);
            default -> sampleCaveBiome(x, y, z - CAVE_BIOME_BLEND_RADIUS);
        };
        return neighbor != null ? neighbor : center;
    }

    static int caveBlendRandom(long seed, int x, int y, int z) {
        long scrambled = ((seed + BlockPosition.toLong(x, y, z)) ^ RANDOM_MULTIPLIER) & RANDOM_MASK;
        return (int) (((scrambled * RANDOM_MULTIPLIER + RANDOM_ADDEND) & RANDOM_MASK) >>> 16);
    }

    private IrisBiome sampleCaveBiome(int x, int y, int z) {
        if (inputs.captures(x, z)) {
            return inputs.resolve(x, y, z);
        }
        long key = BlockPosition.toLong(x, y, z);
        IrisBiome cachedBiome = caveBiomeCache.get(key);
        if (cachedBiome != null) {
            return cachedBiome;
        }

        IrisBiome resolvedBiome = inputs.resolve(x, y, z);
        if (resolvedBiome != null) {
            caveBiomeCache.put(key, resolvedBiome);
        }
        return resolvedBiome;
    }

    IrisBiome customBiome(String customBiome) {
        if (customBiomeCache.containsKey(customBiome)) {
            return customBiomeCache.get(customBiome);
        }

        IrisBiome loaded = inputs.engine.getData().getBiomeLoader().load(customBiome);
        customBiomeCache.put(customBiome, loaded);
        return loaded;
    }
}
