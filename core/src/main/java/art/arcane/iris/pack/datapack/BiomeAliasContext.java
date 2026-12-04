package art.arcane.iris.pack.datapack;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisBiomeCustom;
import art.arcane.iris.generation.biome.IrisCustomBiomeAliasResolver;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.world.history.GenerationRegistryContract;
import art.arcane.iris.world.history.GenerationRegistryContract.PhysicalResourceKey;
import art.arcane.iris.world.history.GenerationRegistryContractFactory;

import java.io.IOException;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * How a pack's custom biomes are named in the compiled datapack: content-addressed for ordinary packs, with the
 * legacy aliases for a legacy world pack, and exactly as recorded for a pack retained by a world's history.
 */
record BiomeAliasContext(
        boolean retainAllLegacyAliases,
        GenerationRegistryContract retainedContract
) implements IrisCustomBiomeAliasResolver {
    static BiomeAliasContext contentAddressedOnly() {
        return new BiomeAliasContext(false, null);
    }

    static BiomeAliasContext legacyPack() {
        return new BiomeAliasContext(true, null);
    }

    static BiomeAliasContext retained(GenerationRegistryContract registryContract) {
        return new BiomeAliasContext(
                false,
                Objects.requireNonNull(registryContract, "registryContract")
        );
    }

    @Override
    public String physicalResourceKey(
            IrisDimension dimension,
            IrisBiome biome,
            IrisBiomeCustom customBiome,
            String currentPhysicalResourceKey
    ) throws IOException {
        if (retainedContract == null) {
            return currentPhysicalResourceKey;
        }
        return dimension.getLoader().customBiomeResourceKey(dimension, customBiome);
    }

    @Override
    public Collection<String> aliases(
            IrisDimension dimension,
            IrisBiome biome,
            IrisBiomeCustom customBiome,
            String physicalResourceKey
    ) {
        String alias = dimension.getLoadKey().toLowerCase(Locale.ROOT)
                + ":" + customBiome.getId().toLowerCase(Locale.ROOT);
        if (retainAllLegacyAliases) {
            return List.of(alias);
        }
        if (retainedContract == null) {
            return List.of();
        }
        PhysicalResourceKey key = new PhysicalResourceKey(
                GenerationRegistryContractFactory.BIOME_REGISTRY,
                alias
        );
        return retainedContract.definitions().containsKey(key) ? List.of(alias) : List.of();
    }

    @Override
    public String generatedSource(
            String registryKey,
            String resourceKey,
            String currentSource,
            IDataFixer fixer
    ) throws IOException {
        if (retainedContract == null) {
            return currentSource;
        }
        PhysicalResourceKey key = new PhysicalResourceKey(registryKey, resourceKey);
        return GenerationRegistryContractFactory.renderGeneratedSource(retainedContract, key, fixer);
    }
}
