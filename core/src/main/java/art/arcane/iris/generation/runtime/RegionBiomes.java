package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.terrain.InferredType;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.stream.interpolation.Interpolated;

import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiFunction;

/** The biome each prepared region picks at a place, one stream for each of its biome lists. */
final class RegionBiomes {
    /**
     * The biome stream of a sea or shore list a region leaves empty. It answers null everywhere, which tells the
     * surface resolution to keep the column's own biome instead of converting it.
     */
    static final ProceduralStream<IrisBiome> NONE = ProceduralStream.of((x, z) -> null,
            Interpolated.of(value -> 0D, value -> null));

    private final Map<IrisRegion, Map<InferredType, ProceduralStream<IrisBiome>>> streams;
    private final boolean sealess;

    private RegionBiomes(Map<IrisRegion, Map<InferredType, ProceduralStream<IrisBiome>>> streams) {
        this.streams = streams;
        this.sealess = streams.values().stream().anyMatch(region -> region.get(InferredType.SEA) == NONE);
    }

    static RegionBiomes compile(
            Iterable<IrisRegion> regions,
            List<InferredType> types,
            BiFunction<IrisRegion, InferredType, ProceduralStream<IrisBiome>> compiler
    ) {
        IdentityHashMap<IrisRegion, Map<InferredType, ProceduralStream<IrisBiome>>> compiled = new IdentityHashMap<>();
        for (IrisRegion region : regions) {
            if (compiled.containsKey(region)) {
                continue;
            }
            EnumMap<InferredType, ProceduralStream<IrisBiome>> regionStreams = new EnumMap<>(InferredType.class);
            for (InferredType type : types) {
                regionStreams.put(type, Objects.requireNonNull(compiler.apply(region, type)));
            }
            compiled.put(region, regionStreams);
        }
        return new RegionBiomes(compiled);
    }

    ProceduralStream<IrisBiome> stream(IrisRegion region, InferredType type) {
        Map<InferredType, ProceduralStream<IrisBiome>> regionStreams = streams.get(region);
        if (regionStreams == null) {
            String regionKey = region == null || region.getLoadKey() == null || region.getLoadKey().isBlank()
                    ? "<unkeyed>"
                    : region.getLoadKey();
            throw new IllegalStateException("Inferred-biome streams were not prepared for region '"
                    + regionKey + "'.");
        }
        ProceduralStream<IrisBiome> stream = regionStreams.get(type);
        if (stream == null) {
            throw new IllegalStateException("Inferred-biome stream was not prepared for type " + type + ".");
        }
        return stream;
    }

    /** Whether any prepared region lists no sea biomes, so that its continental sea picks from its land. */
    boolean sealess() {
        return sealess;
    }

    /** The biome list a spot's base biome comes from: the continent's choice, or land where the region has no sea. */
    InferredType baseType(IrisRegion region, InferredType continent) {
        return sealess && continent == InferredType.SEA && stream(region, InferredType.SEA) == NONE
                ? InferredType.LAND
                : continent;
    }
}
