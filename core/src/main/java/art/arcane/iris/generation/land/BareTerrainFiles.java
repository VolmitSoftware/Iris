package art.arcane.iris.generation.land;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisBiomeGeneratorLink;
import art.arcane.iris.generation.noise.IrisGenerator;
import art.arcane.iris.generation.terrain.InferredType;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.generation.terrain.TerrainFiles;
import art.arcane.iris.pack.value.Weighted;
import art.arcane.volmlib.util.collection.KList;

/** The files of a pack that also know what a bare region holds. */
public record BareTerrainFiles(TerrainFiles files, LandRegions.BareRegion bare) implements TerrainFiles {
    @Override
    public KList<IrisRegion> regions(IrisDimension dimension) {
        return files.regions(dimension);
    }

    @Override
    public KList<Weighted<IrisRegion>> weightedRegions(IrisDimension dimension) {
        return files.weightedRegions(dimension);
    }

    @Override
    public KList<IrisBiome> biomes(IrisRegion region, InferredType type) {
        return region != bare.region() ? files.biomes(region, type) : type == InferredType.LAND ? new KList<>(bare.biome()) : new KList<>();
    }

    @Override
    public KList<Weighted<IrisBiome>> weightedBiomes(IrisRegion region, InferredType type) {
        return files.weightedBiomes(region, type);
    }

    @Override
    public KList<IrisBiome> children(IrisBiome biome) {
        return files.children(biome);
    }

    @Override
    public KList<Weighted<IrisBiome>> weightedChildren(IrisBiome biome) {
        return files.weightedChildren(biome);
    }

    @Override
    public IrisGenerator generator(IrisBiomeGeneratorLink link) {
        return files.generator(link);
    }
}
