package art.arcane.iris.world.history;

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyPolicy;

import java.io.IOException;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import art.arcane.iris.generation.locator.ChunkGenerationSemantics;

public final class SavedBiomeRecovery {
    private static final int CHUNK_WIDTH = 16;

    private SavedBiomeRecovery() {
    }

    public static Optional<SavedBiomeChunk> recover(Input input) throws IOException {
        Objects.requireNonNull(input, "input");
        Optional<ChunkGenerationSemantics> recorded = input.history().semantics(input.chunkX(), input.chunkZ());
        if (recorded.isEmpty() || !isSealedWithOneBiomeAndRegion(recorded.get())) {
            return Optional.empty();
        }
        ChunkGenerationSemantics semantics = recorded.get();
        GenerationActivation activation = input.history().resolveActivation(input.chunkX(), input.chunkZ());
        if (activation.activationId() != semantics.activationId()) {
            return Optional.empty();
        }
        String biomeKey = semantics.surfaceBiomeKeys().iterator().next();
        String regionKey = semantics.regionKeys().iterator().next();
        if (!onlyKey(semantics.caveBiomeKeys(), biomeKey)) {
            return Optional.empty();
        }
        IrisDimension dimension = input.dimension();
        GenerationEpoch.DimensionContract contract = input.history().resolveEpoch(input.chunkX(), input.chunkZ())
                .dimensionContract();
        if (!dimensionCanOnlyPlace(dimension, contract, biomeKey, regionKey)) {
            return Optional.empty();
        }
        IrisRegion region = input.data().getRegionLoader().load(regionKey);
        IrisBiome biome = input.data().getBiomeLoader().load(biomeKey);
        if (!isLoadedAs(region, regionKey, biome, biomeKey)
                || !regionCanOnlyPlace(region, biomeKey)
                || !biomeHasNoVariants(biome, biomeKey)
                || !shoresKeep(biomeKey, dimension, region, biome)
                || hasHistoricalColumns(input, activation)) {
            return Optional.empty();
        }
        return Optional.of(uniformChunk(input, activation, contract, new SavedBiomeChunk.Cell(
                activation.activationId(), biomeKey, regionKey)));
    }

    private static boolean isSealedWithOneBiomeAndRegion(ChunkGenerationSemantics semantics) {
        return semantics.sealed() && semantics.surfaceBiomeKeys().size() == 1 && semantics.regionKeys().size() == 1;
    }

    /** The dimension still has the recorded layout and can place nothing but this region and biome. */
    private static boolean dimensionCanOnlyPlace(
            IrisDimension dimension,
            GenerationEpoch.DimensionContract contract,
            String biomeKey,
            String regionKey
    ) {
        return contract.dimensionKey().equals(dimension.getLoadKey())
                && contract.minHeight() == dimension.getMinHeight()
                && contract.maxHeight() == dimension.getMaxHeight()
                && !contract.upperTerrainEnabled() && !dimension.hasUpperDimension() && !dimension.hasDimensionStack()
                && dimension.getCarving().isEmpty()
                && optionalKey(dimension.getFocus(), biomeKey)
                && optionalKey(dimension.getFocusRegion(), regionKey)
                && singleChoice(dimension.getRegions(), regionKey);
    }

    private static boolean isLoadedAs(IrisRegion region, String regionKey, IrisBiome biome, String biomeKey) {
        return region != null && biome != null
                && regionKey.equals(region.getLoadKey()) && biomeKey.equals(biome.getLoadKey());
    }

    private static boolean regionCanOnlyPlace(IrisRegion region, String biomeKey) {
        return singleChoice(region.getLandBiomes(), biomeKey)
                && singleChoice(region.getSeaBiomes(), biomeKey)
                && singleChoice(region.getShoreBiomes(), biomeKey)
                && singleChoice(region.getCaveBiomes(), biomeKey);
    }

    private static boolean biomeHasNoVariants(IrisBiome biome, String biomeKey) {
        return biome.getChildren().isEmpty() && biome.getFloatingChildBiomes().isEmpty()
                && optionalKey(biome.getCarvingBiome(), biomeKey);
    }

    private static boolean shoresKeep(String biomeKey, IrisDimension dimension, IrisRegion region, IrisBiome biome) {
        return sameShoreBiomes(dimension.getHydrologyPolicy(), biomeKey)
                && sameShoreBiomes(region.getHydrologyPolicy(), biomeKey)
                && sameShoreBiomes(biome.getHydrologyPolicy(), biomeKey);
    }

    private static SavedBiomeChunk uniformChunk(
            Input input,
            GenerationActivation activation,
            GenerationEpoch.DimensionContract contract,
            SavedBiomeChunk.Cell cell
    ) {
        SavedBiomeChunk.Header header = new SavedBiomeChunk.Header(input.chunkX(), input.chunkZ(),
                activation.activationId(), contract.minHeight(), contract.height());
        SavedBiomeChunk.Column column = new SavedBiomeChunk.Column(cell, cell,
                List.of(new SavedBiomeChunk.Span(header.minimumY(), header.maximumYExclusive(), cell)));
        SavedBiomeChunk.Builder builder = SavedBiomeChunk.builder(header);
        for (int localZ = 0; localZ < CHUNK_WIDTH; localZ++) {
            for (int localX = 0; localX < CHUNK_WIDTH; localX++) {
                builder.column(localX, localZ, column);
            }
        }
        return builder.build();
    }

    private static boolean hasHistoricalColumns(Input input, GenerationActivation activation) throws IOException {
        if (activation.isInitial()) {
            return false;
        }
        TransitionGenerationPlan transition = input.history().transitionPlan(activation.activationId());
        int minimumX = Math.multiplyExact(input.chunkX(), 16);
        int minimumZ = Math.multiplyExact(input.chunkZ(), 16);
        for (int localZ = 0; localZ < 16; localZ++) {
            for (int localX = 0; localX < 16; localX++) {
                if (transition.newEpochWeightAt(Math.addExact(minimumX, localX),
                        Math.addExact(minimumZ, localZ)) != 1D) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean singleChoice(Collection<String> keys, String expected) {
        return keys != null && !keys.isEmpty() && onlyKey(keys, expected);
    }

    private static boolean onlyKey(Collection<String> keys, String expected) {
        for (String key : keys) {
            if (!expected.equals(key)) {
                return false;
            }
        }
        return true;
    }

    private static boolean optionalKey(String key, String expected) {
        return key != null && (key.isEmpty() || expected.equals(key));
    }

    private static boolean sameShoreBiomes(IrisHydrologyPolicy policy, String biomeKey) {
        return policy == null || policy.getShoreBiomes() == null || onlyKey(policy.getShoreBiomes(), biomeKey);
    }

    public record Input(GenerationHistory history, int chunkX, int chunkZ, IrisData data, IrisDimension dimension) {
        public Input {
            Objects.requireNonNull(history, "history");
            Objects.requireNonNull(data, "data");
            Objects.requireNonNull(dimension, "dimension");
        }
    }
}
