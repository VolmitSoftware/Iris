package art.arcane.iris.generation.terrain;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisBiomeGeneratorLink;
import art.arcane.iris.generation.block.DataProvider;
import art.arcane.iris.generation.noise.IrisGenerator;
import art.arcane.iris.pack.value.Weighted;
import art.arcane.volmlib.util.collection.KList;

/** The files of a loaded pack, without those this Minecraft version cannot generate. */
public record PackTerrainFiles(DataProvider pack) implements TerrainFiles {
    @Override
    public KList<IrisRegion> regions(IrisDimension dimension) {
        KList<IrisRegion> regions = new KList<>();
        for (IrisRegion region : pack.getData().getRegionLoader().loadAll(dimension.getRegionKeys())) {
            if (!region.isCompatExcluded()) {
                regions.add(region);
            }
        }
        return regions;
    }

    @Override
    public KList<Weighted<IrisRegion>> weightedRegions(IrisDimension dimension) {
        return dimension.getWeightedRegions(pack.getData());
    }

    @Override
    public KList<IrisBiome> biomes(IrisRegion region, InferredType type) {
        KList<IrisBiome> biomes = new KList<>();
        for (IrisBiome biome : pack.getData().getBiomeLoader().loadAll(region.getBiomeKeys(type))) {
            if (!biome.isCompatExcluded()) {
                biomes.add(biome.withInferredType(type));
            }
        }
        return biomes;
    }

    @Override
    public KList<Weighted<IrisBiome>> weightedBiomes(IrisRegion region, InferredType type) {
        return region.getWeightedBiomes(pack.getData(), type);
    }

    @Override
    public KList<IrisBiome> children(IrisBiome biome) {
        KList<IrisBiome> children = new KList<>();
        for (IrisBiome child : biome.getRealChildren(pack)) {
            children.add(child.withInferredType(biome.getInferredType()));
        }
        return children;
    }

    @Override
    public KList<Weighted<IrisBiome>> weightedChildren(IrisBiome biome) {
        KList<Weighted<IrisBiome>> children = new KList<>();
        for (Weighted<IrisBiome> child : biome.getWeightedChildren(pack)) {
            children.add(new Weighted<>(child.value().withInferredType(biome.getInferredType()), child.weight()));
        }
        return children;
    }

    @Override
    public IrisGenerator generator(IrisBiomeGeneratorLink link) {
        return link.getCachedGenerator(pack);
    }
}
