package art.arcane.iris.generation.terrain;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisBiomeGeneratorLink;
import art.arcane.iris.generation.noise.IrisGenerator;
import art.arcane.iris.pack.value.Weighted;
import art.arcane.volmlib.util.collection.KList;

/**
 * Finds the files a terrain names, leaving out what cannot generate. A biome comes back as the type of the list that
 * names it, a child as the type of its parent, and the same question always gets the same objects.
 */
public interface TerrainFiles {
    KList<IrisRegion> regions(IrisDimension dimension);

    KList<Weighted<IrisRegion>> weightedRegions(IrisDimension dimension);

    KList<IrisBiome> biomes(IrisRegion region, InferredType type);

    KList<Weighted<IrisBiome>> weightedBiomes(IrisRegion region, InferredType type);

    KList<IrisBiome> children(IrisBiome biome);

    KList<Weighted<IrisBiome>> weightedChildren(IrisBiome biome);

    IrisGenerator generator(IrisBiomeGeneratorLink link);
}
