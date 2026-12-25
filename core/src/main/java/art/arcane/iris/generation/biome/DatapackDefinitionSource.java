package art.arcane.iris.generation.biome;

import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.pack.datapack.IDataFixer;
import art.arcane.iris.world.history.GenerationRegistryContract;
import art.arcane.iris.world.history.GenerationRegistryContractFactory;

import java.io.IOException;
import java.util.Locale;
import java.util.Objects;

/** Datapack definitions come from the pack itself, or from the contract a world's generation history recorded. */
public record DatapackDefinitionSource(GenerationRegistryContract retainedContract) {
    private static final DatapackDefinitionSource CURRENT_PACK = new DatapackDefinitionSource(null);

    public static DatapackDefinitionSource currentPack() {
        return CURRENT_PACK;
    }

    public static DatapackDefinitionSource retained(GenerationRegistryContract contract) {
        return new DatapackDefinitionSource(Objects.requireNonNull(contract, "contract"));
    }

    public String biomeKey(
            IrisDimension dimension,
            IrisBiomeCustom customBiome,
            String currentKey
    ) throws IOException {
        if (retainedContract == null || isVanillaPreview(dimension, customBiome)) {
            return currentKey;
        }
        return dimension.getLoader().customBiomeResourceKey(dimension, customBiome);
    }

    /** A preview has no recorded custom definition, so its authored one is emitted for the next start. */
    public String biomeSource(
            IrisDimension dimension,
            IrisBiomeCustom customBiome,
            String resourceKey,
            String currentSource,
            IDataFixer fixer
    ) throws IOException {
        if (isVanillaPreview(dimension, customBiome)) {
            return currentSource;
        }
        return definition(GenerationRegistryContractFactory.BIOME_REGISTRY, resourceKey, currentSource, fixer);
    }

    public String definition(
            String registryKey,
            String resourceKey,
            String currentSource,
            IDataFixer fixer
    ) throws IOException {
        if (retainedContract == null) {
            return currentSource;
        }
        return GenerationRegistryContractFactory.renderGeneratedSource(retainedContract,
                new GenerationRegistryContract.PhysicalResourceKey(registryKey, resourceKey), fixer);
    }

    private boolean isVanillaPreview(IrisDimension dimension, IrisBiomeCustom customBiome) {
        if (retainedContract == null) {
            return false;
        }
        String logicalKey = (dimension.getLoadKey() + ":" + customBiome.getId()).toLowerCase(Locale.ROOT);
        return retainedContract.studioBiomeBindings().getOrDefault(logicalKey, "").startsWith("minecraft:");
    }
}
