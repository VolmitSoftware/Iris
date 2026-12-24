package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.terrain.InferredType;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.volmlib.util.stream.ProceduralStream;

import java.util.Collection;

/**
 * What a place gives a group of generators. A region, a biome list or a picked biome whose biomes all agree answers
 * without the biome of the place.
 */
final class RegionLinks {
    private final TerrainGenerators terrain;
    private final RegionBounds bounds;
    private final BiomeLayout layout;
    private final ProceduralStream<InferredType> continents;

    RegionLinks(Collection<IrisRegion> regions, TerrainGenerators terrain, BiomeLayout layout, ProceduralStream<InferredType> continents) {
        this.terrain = terrain;
        this.bounds = RegionBounds.compile(regions, terrain.groups(), layout, terrain::links);
        this.layout = layout;
        this.continents = continents;
    }

    /** @param pick what is already known about the place beyond its region, or null */
    GeneratorBounds at(int group, IrisRegion region, RegionBounds.Pick pick, double x, double z, Memory memory) {
        RegionBounds.Constants constants = bounds.of(region);
        GeneratorBounds constant = constants == null ? null : constants.any(group);
        if (constant != null) {
            return constant;
        }
        InferredType type = pick != null ? pick.type() : layout.regions().baseType(region, continents.get(x, z));
        constant = constants == null ? null : constants.typed(type, group);
        if (constant != null) {
            return constant;
        }
        IrisBiome picked = pick != null ? pick.biome() : layout.regions().stream(region, type).get(x, z);
        constant = bounds.pick(picked, group);
        if (constant != null) {
            if (pick == null) {
                memory.remember(x, z, new RegionBounds.Pick(region, type, picked));
            }
            return constant;
        }
        return terrain.links(group, memory.remember(x, z, layout.implode(picked, x, z)));
    }

    /** Keeps what was found out about a place: a {@link RegionBounds.Pick} or the biome itself. */
    interface Memory {
        <T> T remember(double x, double z, T sample);
    }
}
