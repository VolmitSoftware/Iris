package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.terrain.InferredType;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.stream.interpolation.Interpolated;

import java.util.Collections;
import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiFunction;

/** Each prepared region's biome pick per inferred type, compiled once per region identity and shared by every read. */
record InferredBiomeStreams(Map<IrisRegion, Map<InferredType, ProceduralStream<IrisBiome>>> byRegion) {
    /**
     * The biome stream of a sea or shore list a region leaves empty. It answers null everywhere, which tells the
     * surface resolution to keep the column's own biome instead of converting it.
     */
    static final ProceduralStream<IrisBiome> NO_BIOMES = ProceduralStream.of((x, z) -> null,
            Interpolated.of(value -> 0D, value -> null));
    private static final InferredType[] PREPARATION_ORDER = {
            InferredType.LAND,
            InferredType.CAVE,
            InferredType.SEA,
            InferredType.SHORE
    };

    static InferredBiomeStreams compile(
            Iterable<IrisRegion> regions,
            BiFunction<IrisRegion, InferredType, ProceduralStream<IrisBiome>> compiler
    ) {
        IdentityHashMap<IrisRegion, Map<InferredType, ProceduralStream<IrisBiome>>> compiled = new IdentityHashMap<>();
        for (IrisRegion region : regions) {
            if (compiled.containsKey(region)) {
                continue;
            }
            EnumMap<InferredType, ProceduralStream<IrisBiome>> regionStreams = new EnumMap<>(InferredType.class);
            for (InferredType inferredType : PREPARATION_ORDER) {
                regionStreams.put(inferredType, Objects.requireNonNull(compiler.apply(region, inferredType)));
            }
            compiled.put(region, Collections.unmodifiableMap(regionStreams));
        }
        return new InferredBiomeStreams(Collections.unmodifiableMap(compiled));
    }

    ProceduralStream<IrisBiome> stream(IrisRegion region, InferredType inferredType) {
        Map<InferredType, ProceduralStream<IrisBiome>> regionStreams = byRegion.get(region);
        if (regionStreams == null) {
            String regionKey = region == null || region.getLoadKey() == null || region.getLoadKey().isBlank()
                    ? "<unkeyed>"
                    : region.getLoadKey();
            throw new IllegalStateException("Inferred-biome streams were not prepared for region '"
                    + regionKey + "'.");
        }
        ProceduralStream<IrisBiome> stream = regionStreams.get(inferredType);
        if (stream == null) {
            throw new IllegalStateException("Inferred-biome stream was not prepared for type " + inferredType + ".");
        }
        return stream;
    }

    /** Whether any prepared region left the given biome list empty. */
    boolean lacks(InferredType inferredType) {
        for (Map<InferredType, ProceduralStream<IrisBiome>> regionStreams : byRegion.values()) {
            if (regionStreams.get(inferredType) == NO_BIOMES) {
                return true;
            }
        }
        return false;
    }

    /** The biome list a spot's base biome comes from: the continent's choice, or land where the region has no sea. */
    InferredType baseType(IrisRegion region, InferredType continent) {
        return continent == InferredType.SEA && stream(region, InferredType.SEA) == NO_BIOMES
                ? InferredType.LAND
                : continent;
    }
}
