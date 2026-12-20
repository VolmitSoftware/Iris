package art.arcane.iris.generation.biome;

import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.pack.datapack.IDataFixer;
import art.arcane.iris.world.history.GenerationRegistryContract;
import art.arcane.iris.world.history.GenerationRegistryContractFactory;

import java.io.IOException;
import java.util.Collection;
import java.util.List;
import java.util.Locale;

@FunctionalInterface
public interface IrisCustomBiomeAliasResolver {
    Collection<String> aliases(
            IrisDimension dimension,
            IrisBiome biome,
            IrisBiomeCustom customBiome,
            String physicalResourceKey
    );

    default GenerationRegistryContract retainedContract() {
        return null;
    }

    private boolean isVanillaPreview(IrisDimension dimension, IrisBiomeCustom customBiome) {
        if (retainedContract() == null) return false;
        String logical = (dimension.getLoadKey() + ":" + customBiome.getId()).toLowerCase(Locale.ROOT);
        return retainedContract().studioBiomeBindings().getOrDefault(logical, "").startsWith("minecraft:");
    }

    default String physicalResourceKey(
            IrisDimension dimension,
            IrisBiome biome,
            IrisBiomeCustom customBiome,
            String currentPhysicalResourceKey
    ) throws IOException {
        if (retainedContract() == null || isVanillaPreview(dimension, customBiome)) {
            return currentPhysicalResourceKey;
        }
        return dimension.getLoader().customBiomeResourceKey(dimension, customBiome);
    }

    /** A preview has no recorded custom definition. Emit its authored key at startup, keeping aliases strict. */
    default String generatedBiomeSource(
            IrisDimension dimension,
            IrisBiomeCustom customBiome,
            String currentPhysicalKey,
            String resourceKey,
            String currentSource,
            IDataFixer fixer
    ) throws IOException {
        if (currentPhysicalKey.equals(resourceKey) && isVanillaPreview(dimension, customBiome)) {
            return currentSource;
        }
        return generatedSource(GenerationRegistryContractFactory.BIOME_REGISTRY, resourceKey, currentSource, fixer);
    }

    default String generatedSource(
            String registryKey,
            String resourceKey,
            String currentSource,
            IDataFixer fixer
    ) throws IOException {
        if (retainedContract() == null) return currentSource;
        return GenerationRegistryContractFactory.renderGeneratedSource(retainedContract(),
                new GenerationRegistryContract.PhysicalResourceKey(registryKey, resourceKey), fixer);
    }

    static IrisCustomBiomeAliasResolver none() {
        return (dimension, biome, customBiome, physicalResourceKey) -> List.of();
    }
}
