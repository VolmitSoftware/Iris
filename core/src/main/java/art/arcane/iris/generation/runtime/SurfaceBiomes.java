package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.hydrology.raster.ChunkWaterRaster;
import art.arcane.iris.generation.hydrology.raster.WaterRole;
import art.arcane.iris.generation.terrain.InferredType;
import art.arcane.iris.generation.terrain.IrisRegion;

import java.util.List;

import static art.arcane.iris.generation.runtime.BlockCoordinates.block;

/**
 * The biome a column's surface shows once its terrain height, the coast and hydrology water move it off the base
 * biome: the natural surface, the surface with hydrology shore bands, and the surface a spot would get in another
 * region.
 */
final class SurfaceBiomes {
    /** The heights the surface reads when a column is sampled, so a replaced height stream is seen at once. */
    interface Terrain {
        double naturalHeight(double x, double z);

        double naturalHeight(double x, double y, double z);

        double baseHeight(double x, double z);

        double height(double x, double z);

        /** The sea level at the column, which a historical neighbour can move. */
        double seaLevel(double x, double z);

        /** The dimension's own fluid height. */
        double fluidHeight();
    }

    private final BiomeSelection selection;
    private final SurfaceBiomeResolver resolver;
    private final EffectiveWaterField water;
    private final HydrologyShoreBiomes shoreBiomes;
    private final boolean shoreBands;
    private final BiomeLineages lineages;
    private final Terrain terrain;

    SurfaceBiomes(BiomeSelection selection, SurfaceBiomeResolver resolver, EffectiveWaterField water,
                  HydrologyShoreBiomes shoreBiomes, boolean shoreBands, BiomeLineages lineages, Terrain terrain) {
        this.selection = selection;
        this.resolver = resolver;
        this.water = water;
        this.shoreBiomes = shoreBiomes;
        this.shoreBands = shoreBands;
        this.lineages = lineages;
        this.terrain = terrain;
    }

    /** The biome that shapes a column's 3D terrain, resolved against the height before 3D terrain reshapes it. */
    IrisBiome terrain3DBiome(int x, int z) {
        IrisBiome focused = selection.focus().biomeAt(x, z);
        if (focused != null) {
            return focused;
        }
        IrisBiome mapped = selection.mappedBiomeAt(x, z);
        return mapped == null
                ? resolve(terrain.baseHeight(x, z), selection.baseBiomes().get(x, z),
                        selection.regions().get(x, z), x, z, terrain.fluidHeight())
                : mapped;
    }

    IrisBiome naturalTrue(double x, double z) {
        IrisBiome mapped = selection.mappedBiomeAt(x, z);
        return mapped == null
                ? resolve(terrain.naturalHeight(x, z), selection.baseBiomes().get(x, z), selection.regions().get(x, z), x, z,
                terrain.seaLevel(x, z))
                : mapped;
    }

    IrisBiome naturalTrue(double x, double y, double z) {
        IrisBiome mapped = selection.mappedBiomeAt(x, z);
        return mapped == null
                ? resolve(terrain.naturalHeight(x, y, z), selection.baseBiomes().get(x, z), selection.regions().get(x, z), x, z,
                terrain.seaLevel(x, z))
                : mapped;
    }

    /** The surface biome a column would have without any river content, from natural streams only. */
    IrisBiome natural(int x, int z) {
        IrisBiome mapped = selection.mappedBiomeAt(x, z);
        if (mapped != null) {
            return mapped;
        }
        double terrainHeight = terrain.naturalHeight(x, z);
        return resolve(terrainHeight, selection.baseBiomes().get(x, z), selection.regions().get(x, z), x, z,
                terrain.seaLevel(x, z));
    }

    /** The surface biome at the column's final height, with hydrology shore bands and inland water applied. */
    IrisBiome withHydrology(double terrainHeight, double x, double z) {
        IrisBiome shore = shoreBand(terrainHeight, x, z);
        if (shore != null) {
            return shore;
        }
        IrisBiome mapped = selection.mappedBiomeAt(x, z);
        if (mapped != null) {
            return mapped;
        }
        IrisBiome base = selection.baseBiomes().get(x, z);
        if (base.getInferredType() == InferredType.LAND && inlandWater(x, z)) {
            return base;
        }
        return resolve(
                terrainHeight,
                base,
                selection.regions().get(x, z),
                x,
                z,
                terrain.seaLevel(x, z)
        );
    }

    /**
     * The surface biome a spot would get if it belonged to the given region, and the biome list it came from, for
     * previewing one region across the map.
     */
    IrisComplex.BiomePick asIfIn(IrisRegion region, double x, double z) {
        IrisComplex.BiomePick base = selection.basePickIn(region, x, z);
        if (selection.focus().biome() != null) {
            return base;
        }
        SurfaceBiomeResolver regionSurface = new SurfaceBiomeResolver(
                selection.picksIn(region, InferredType.LAND),
                selection.picksIn(region, InferredType.SEA),
                selection.picksIn(region, InferredType.SHORE),
                resolver.shoreSlopes());
        IrisBiome surface = regionSurface.resolve(terrain.height(x, z), base.biome(), region, x, z, terrain.fluidHeight());
        return surface == base.biome() ? base
                : new IrisComplex.BiomePick(selection.implode(surface, x, z), surface.getInferredType());
    }

    /** The base biome at the column and the parents it descends from, leaf first. */
    List<IrisBiome> baseLineage(int x, int z) {
        IrisBiome biome = selection.baseBiomes().get(x, z);
        if (!lineages.inherits(biome) || selection.mapsBiomes() && selection.mappedBiomeAt(x, z) != null) {
            return lineages.root(biome);
        }
        return childLineage(biome, x, z);
    }

    private boolean inlandWater(double x, double z) {
        int blockX = block(x);
        int blockZ = block(z);
        ChunkWaterRaster raster = water.rasterAt(blockX, blockZ);
        if (raster.empty()) {
            return false;
        }
        WaterRole role = raster.role(blockX & 15, blockZ & 15);
        return role.wet() && role != WaterRole.MOUTH && role != WaterRole.INLET && water.seamWeight(blockX, blockZ) != 0D;
    }

    private IrisBiome shoreBand(double terrainHeight, double x, double z) {
        int blockX = block(x);
        int blockZ = block(z);
        ChunkWaterRaster raster = water.rasterAt(blockX, blockZ);
        if (raster.empty()) {
            return null;
        }
        int distance = raster.shoreDistance(blockX & 15, blockZ & 15);
        if (distance == 0 || distance >= ChunkWaterRaster.MAX_SHORE_DISTANCE || terrainHeight < terrain.seaLevel(x, z)
                || water.seamWeight(blockX, blockZ) == 0D) {
            return null;
        }
        if (!shoreBands) {
            return null;
        }
        IrisBiome shore = shoreBiomes.select(baseLineage(blockX, blockZ), selection.regions().get(x, z), blockX, blockZ, distance);
        return shore == null ? null : selection.implode(shore, x, z);
    }

    private List<IrisBiome> childLineage(IrisBiome biome, int x, int z) {
        IrisBiome[] rootFirst = new IrisBiome[IrisBiome.CHILD_HOPS + 1];
        IrisBiome current = selection.pickedBaseBiome(x, z);
        rootFirst[0] = current;
        int size = 1;
        for (int hop = 0; hop < IrisBiome.CHILD_HOPS && !current.getChildren().isEmpty(); hop++) {
            IrisBiome picked = selection.pickChild(current, x, z);
            if (picked == current) {
                break;
            }
            rootFirst[size++] = picked;
            current = picked;
        }
        if (current != biome) {
            throw new IllegalStateException("The child chain at " + x + "," + z + " ends at biome " + current.getLoadKey()
                    + ", but the base biome there is " + biome.getLoadKey());
        }
        IrisBiome[] leafFirst = new IrisBiome[size];
        for (int index = 0; index < size; index++) {
            leafFirst[index] = rootFirst[size - 1 - index];
        }
        return lineages.chain(leafFirst);
    }

    private IrisBiome resolve(double height, IrisBiome biome, IrisRegion region, double x, double z, double fluidHeight) {
        IrisBiome resolved = resolver.resolve(height, biome, region, x, z, fluidHeight);
        return resolved == biome ? biome : selection.implode(resolved, x, z);
    }
}
